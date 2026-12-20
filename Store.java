import java.sql.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.*;
import javax.swing.*;
import com.sun.net.httpserver.*;

public class Store {
 static String env(String k,String d){return System.getenv().getOrDefault(k,d);}
 static Connection open() throws SQLException {
  Connection db=DriverManager.getConnection("jdbc:mysql://"+env("DB_HOST","localhost:3306")+"/leaf_books?characterEncoding=UTF-8",env("DB_USER","root"),env("DB_PASS",""));
  db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
  return db;
 }
 Connection c;
 Store(Connection db){c=db;}
 PreparedStatement prepare(String sql,Object...args)throws SQLException{
  var p=c.prepareStatement(sql);
  for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
  return p;
 }
 void run(String sql,Object...args)throws SQLException{
  try(var p=prepare(sql,args)){if(p.executeUpdate()==0&&!sql.startsWith("call"))throw new SQLException("记录不存在或状态不允许");}
 }
 String one(String sql,Object...args)throws SQLException{
  try(var p=prepare(sql,args);var r=p.executeQuery()){
   if(!r.next())throw new SQLException("未找到记录");
   return r.getString(1);
  }
 }
 static String hash(String pw,String salt)throws Exception{
  return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pw.toCharArray(),salt.getBytes(),150000,256)).getEncoded());
 }
 static int positive(String s){
  int n=Integer.parseInt(s);
  if(n<=0)throw new IllegalArgumentException("请输入正整数");
  return n;
 }
 void need(String id,String b,int n)throws Exception{
  one("select n from inventory where b=? for update",b);
  run("insert into shortage(b,qty,manual_qty,reason) values(?,?,?,'顾客需求') on duplicate key update qty=greatest(qty,?),manual_qty=greatest(manual_qty,?)",b,n,n,n,n);
  request(id,b,n);
 }
 void request(String id,String b,int n)throws Exception{
  run("insert into requests(id,b,qty) values(?,?,?) on duplicate key update qty=?,reply='待回复'",id,b,n,n);
 }
 static class InsufficientBalance extends Exception{
  InsufficientBalance(BigDecimal total,BigDecimal available){
   super("本单应付 "+total+" 元，可用金额（含信用额度） "+available+" 元，还差 "+total.subtract(available)+" 元。");
  }
 }
 BigDecimal available(String id)throws SQLException{
  return new BigDecimal(one("select balance-coalesce((select sum(round(unit*qty*rate,2)-round(unit*sent*rate,2)) from orders join detail using(o) where orders.id=customer.id and sent<qty and not exists(select 1 from ledger l where l.o=orders.o)),0) from customer where id=?",id)).setScale(2);
 }
 void order(String id,String items,String address)throws Exception{
  // 同一客户串行下单，仅旧版未结清订单需要预留余额。
  BigDecimal rate=new BigDecimal(one("select rate from customer join credit using(lv) where id=? for update of customer",id));
  BigDecimal funds=available(id),total=BigDecimal.ZERO;
  record Line(String book,int qty,BigDecimal price){}
  var lines=new ArrayList<Line>();
  for(String item:items.split(",",-1)){
   String[] pair=item.trim().split(":",-1);
   if(pair.length!=2)throw new Exception("格式为 B1:2,B2:1");
   String b=pair[0];int n=positive(pair[1]);
   BigDecimal price=new BigDecimal(one("select price from book where active=1 and b=? for share",b));
   total=total.add(price.multiply(rate).multiply(BigDecimal.valueOf(n)).setScale(2,java.math.RoundingMode.HALF_UP));
   lines.add(new Line(b,n,price));
  }
  String limit=one("select case when lv=5 then null when lv>=3 then quota else 0 end from customer where id=?",id);
  if(limit!=null){
   BigDecimal capacity=funds.add(new BigDecimal(limit));
   if(capacity.compareTo(total)<0)throw new InsufficientBalance(total,capacity);
  }
  run("insert into orders(id,addr,rate) select id,if(?='',addr,?),? from customer where id=?",address,address,rate,id);
  String o=one("select last_insert_id()");
  for(Line line:lines){
   String b=line.book();
   run("insert into detail(o,b,qty,unit) values(?,?,?,?)",o,b,line.qty(),line.price());
   run("update inventory set n=n where b=?",b);
   if(!"0".equals(one("select count(*) from shortage where b=? and qty>0",b)) &&
      Integer.parseInt(one("select sum(qty-sent)-n from inventory join detail using(b) where b=? group by n",b))>0)
    request(id,b,line.qty());
  }
  run("update customer set balance=balance-? where id=?",total,id);
  run("insert into ledger(id,delta,after_balance,o) select id,?,balance,? from customer where id=?",total.negate(),o,id);
 }
 static final boolean demoRecharge="127.0.0.1".equals(env("WEB_BIND","127.0.0.1"))
     && Boolean.parseBoolean(env("DEMO_RECHARGE","true"));
 void recharge(String user,String amount)throws Exception{
  if(amount==null||!amount.matches("[0-9]{1,14}([.][0-9]{1,2})?"))
   throw new IllegalArgumentException("请输入最多两位小数的充值金额");
  var v=new java.math.BigDecimal(amount);
  if(v.signum()<=0)throw new IllegalArgumentException("充值金额必须为正");
  run("update customer set balance=balance+? where id=?",v,user);
  run("insert into ledger(id,delta,after_balance) select id,?,balance from customer where id=?",v,user);
 }
 void publish(String user,String b,String title,String author,String press,String price,String cost,String tags)throws Exception{
  String sid=one("select sid from vendor_login where id=?",user);
  if(b==null||!b.matches("[A-Za-z0-9_-]{1,30}")||title.isBlank()||author.isBlank()||press.isBlank()||tags.isBlank())
   throw new SQLException("请检查书号和书目信息");
  String w="V"+UUID.randomUUID().toString().replace("-","").substring(0,24);
  admin(0,w,title,author,tags);
  run("insert into book values(?,?,1,?,?,?,'',0)",b,w,title,press,price);
  admin(4,b,sid,cost);
  run("insert into vendor_title values(?,?)",b,sid);
 }
 static String[] actions={
 "作品 作品号 作品名 作者逗号分隔 关键词逗号分隔",
 "书目 书号 作品号 册序 书名 出版社 价格 目录可选 在售1或0",
 "盘点 书号 实存 最低量 库位","供应商 供应商号 名称 联系人 电话 地址","报价 书号 供应商号 供价",
 "缺书 书号 数量 原因 供应商号可选","采购 书号 供应商号 数量","入库 采购号 数量",
 "充值 用户名 收款金额","信用 用户名 等级 额度","发货 订单号 书号 数量 运单号",
 "回复 用户名 书号 内容","询价回复 询价号 报价内容","供应商授权 顾客账号 供应商号","整套书 套装书号 分册书名逗号分隔"};
 void admin(int i,String...a)throws Exception{
  switch(i){
   case 0 -> {
    run("insert into works values(?,?) on duplicate key update title=values(title)",a[0],a[1]);
    for(int j=2;j<=3;j++){
     String table=j==2?"author":"tags";
     try(var p=prepare("delete from "+table+" where w=?",a[0])){p.executeUpdate();}
     int pos=0;
     for(String s:a[j].split("[,，]"))run("insert into "+table+" values(?,?,?)",a[0],++pos,s.trim());
    }
   }
   case 1 -> {
    if(!"0".equals(one("select count(*) from book where w=? and vol=? and b<>?",a[1],a[2],a[0])))
     throw new SQLException("此作品的册序已存在，请核对书号");
    if("0".equals(one("select count(*) from book where b=?",a[0])))
     run("insert into book values(?,?,?,?,?,?,?,?)",(Object[])a);
    else run("update book set w=?,vol=?,name=?,press=?,price=?,toc=?,active=? where b=?",a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[0]);
   }
   case 14 -> {
    String[] parts=a[1].split("[,，]",-1);
    if(parts.length<2)throw new SQLException("整套书至少需要两册");
    try(var ps=prepare("delete from bundle_part where b=?",a[0])){ps.executeUpdate();}
    int pos=0;
    for(String part:parts){
     if(part.isBlank())throw new SQLException("分册书名不能为空");
     run("insert into bundle_part values(?,?,?)",a[0],++pos,part.trim());
    }
   }
   case 2 -> run("update inventory set n=?,low=?,shelf=? where b=?",a[1],a[2],a[3],a[0]);
   case 3 -> run("insert into supplier(sid,company,contact,phone,address) values(?,?,?,?,?) on duplicate key update company=values(company),contact=values(contact),phone=values(phone),address=values(address)",a[0],a[1],a[2],a[3],a[4]);
   case 4 -> run("insert into offer values(?,?,?) on duplicate key update cost=values(cost)",a[0],a[1],a[2]);
   case 5 -> run("insert into shortage(b,qty,manual_qty,reason,sid) values(?,?,?,?,?) on duplicate key update qty=greatest(qty,values(qty)),manual_qty=values(manual_qty),reason=values(reason),sid=values(sid)",a[0],a[1],a[1],a[2],a.length>3&&!a[3].isBlank()?a[3]:null);
   case 6 -> run("insert into purchase(b,sid,qty,cost) select b,sid,?,cost from offer where b=? and sid=?",positive(a[2]),a[0],a[1]);
   case 7 -> {
    int n=positive(a[1]);
    String p=a[0];
    int left=Integer.parseInt(one("select qty-received from purchase where p=?",p));
    if(n>left)throw new SQLException("入库数量超过采购单剩余量（剩 "+left+" 册），请核对后重试");
    run("update purchase set received=received+? where p=? and received+?<=qty",n,p,n);
    run("update inventory join purchase using(b) set n=n+? where p=?",n,p);
   }
   case 8 -> recharge(a[0],a[1]);
   case 9 -> run("update customer set lv=?,quota=? where id=?",a[1],a[2],a[0]);
   case 10 -> run("call ship(?,?,?,?)",a[0],a[1],positive(a[2]),a[3]);
   case 11 -> run("update requests set reply=? where id=? and b=?",a[2],a[0],a[1]);
   case 13 -> run("insert into vendor_login values(?,?) on duplicate key update sid=values(sid)",a[0],a[1]);
   case 12 -> run("update inquiry set reply=? where q=?",a[1],a[0]);
  }
 }
 static String columnName(String key){
  return switch(key){
   case "b" -> "书号";
   case "w" -> "作品编号";
   case "title" -> "作品名";
   case "vol" -> "册序";
   case "name" -> "书名";
   case "press" -> "出版社";
   case "price" -> "定价";
   case "n" -> "库存量";
   case "toc" -> "目录";
   case "active" -> "销售状态";
   case "writers" -> "作者";
   case "keywords" -> "关键词";
   case "low" -> "最低库存";
   case "shelf" -> "库位";
   case "sid" -> "供应商编号";
   case "contact" -> "联系人";
   case "cost" -> "供货价";
   case "qty" -> "数量";
   case "reason" -> "缺书原因";
   case "created" -> "记录时间";
   case "p" -> "采购单号";
   case "received" -> "已入库数量";
   case "id" -> "用户名";
   case "nick" -> "姓名";
   case "addr" -> "收货地址";
   case "balance" -> "账户余额";
   case "lv" -> "信用等级";
   case "quota" -> "透支额度";
   case "t" -> "流水号";
   case "delta" -> "变动金额";
   case "after_balance" -> "变动后余额";
   case "s" -> "发货批次";
   case "o" -> "订单号";
   case "unit" -> "单价";
   case "rate" -> "结算比例";
   case "subtotal" -> "折后小计";
   case "sent" -> "已发数量";
   case "state" -> "发货状态";
   case "tracking" -> "运单号";
   case "amount" -> "本批金额";
   case "reply" -> "回复";
   case "q" -> "询价编号";
   case "company" -> "供应商名称"; case "phone" -> "电话"; case "address" -> "地址";
   case "pos" -> "册序"; case "part" -> "分册书名";
   case "topic" -> "询价内容";
   default -> key;
  };
 }
 // 在新订单开始扣款前升级旧库。两个客户端同时启动时串行执行。
 void upgradePayment()throws Exception{
  if(!"1".equals(one("select get_lock('leaf_books.payment_v2',20)")))throw new SQLException("数据库升级超时");
  try(var st=c.createStatement()){
   if("0".equals(one("select count(*) from information_schema.columns where table_schema=database() and table_name='ledger' and column_name='o'")))
    st.execute("alter table ledger add column o int unique after s, add foreign key(o) references orders(o)");
   String schema=asset("schema.sql");
   if("0".equals(one("select count(*) from information_schema.columns where table_schema=database() and table_name='supplier' and column_name='company'"))){
    st.execute("alter table supplier add company varchar(120),add phone varchar(40),add address varchar(255)");
    st.execute("update supplier set company=contact");
   }
   if("0".equals(one("select count(*) from information_schema.columns where table_schema=database() and table_name='shortage' and column_name='manual_qty'"))){
    st.execute("alter table shortage add manual_qty int not null default 0,add sid varchar(40),add foreign key(b,sid) references offer(b,sid)");
    st.execute("update shortage set manual_qty=qty where reason not in ('库存预警','订单缺货')");
   }
   for(String line:schema.lines().filter(t->t.startsWith("create table if not exists")).toList())st.execute(line);
   if("0".equals(one("select count(*) from staff"))){
    String salt=UUID.randomUUID().toString();
    run("insert into staff(id,name,salt,digest) values('admin','系统管理员',?,?)",salt,hash(env("ADMIN_PASS","admin123"),salt));
   }
   if("0".equals(one("select count(*) from information_schema.triggers where trigger_schema=database() and trigger_name='warn_new'"))){
    for(String obj:new String[]{"trigger warn_stock","procedure ship","trigger warn_new"}){
     int start=schema.indexOf("create "+obj+"(");
     if(start<0)start=schema.indexOf("create "+obj+" ");
     String ddl=schema.substring(start,schema.indexOf("end//",start)+3);
     st.execute("drop "+obj.replace(" "," if exists "));
     st.execute(ddl);
    }
    st.execute("update inventory set n=n");
   }
  }finally{one("select release_lock('leaf_books.payment_v2')");}
 }
 // ===== 店员端视觉主题 =====
 static final java.awt.Color INK=new java.awt.Color(0x14,0x43,0x3C);          // 深墨绿
 static final java.awt.Color CREAM=new java.awt.Color(0xF7,0xF2,0xE4);        // 奶油纸
 static final java.awt.Color PAPER=new java.awt.Color(0xFF,0xFD,0xF6);        // 米白
 static final java.awt.Color GOLD=new java.awt.Color(0xC8,0x8B,0x2E);         // 芥末黄
 static final java.awt.Color ROW_ALT=new java.awt.Color(0xF3,0xEE,0xDE);      // 隔行底色
 static final java.awt.Color SELECT=new java.awt.Color(0xDC,0xE9,0xE0);       // 选中行
 static final java.awt.Font FIELD_FONT=new java.awt.Font("微软雅黑",java.awt.Font.PLAIN,15);
 static final java.awt.Font BTN_FONT=new java.awt.Font("微软雅黑",java.awt.Font.BOLD,16);
 static final java.awt.Font HEAD_FONT=new java.awt.Font("微软雅黑",java.awt.Font.BOLD,16);
 static final java.awt.Font TAB_FONT=new java.awt.Font("微软雅黑",java.awt.Font.BOLD,15);
 static void theme(){
  try{UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());}catch(Exception ignore){}
  UIManager.put("Panel.background",CREAM);
  UIManager.put("OptionPane.background",CREAM);
  UIManager.put("OptionPane.messageForeground",INK);
  UIManager.put("Label.foreground",INK);
  UIManager.put("TextField.background",PAPER);
  UIManager.put("PasswordField.background",PAPER);
  UIManager.put("TabbedPane.background",CREAM);
  UIManager.put("TabbedPane.foreground",INK);
  UIManager.put("Table.background",PAPER);
  UIManager.put("Table.foreground",INK);
  UIManager.put("Table.rowHeight",34);
  UIManager.put("TableHeader.background",INK);
  UIManager.put("TableHeader.foreground",java.awt.Color.WHITE);
  for(String k:new String[]{"Label.font","TextField.font","PasswordField.font","Table.font","OptionPane.messageFont","ComboBox.font"})
   UIManager.put(k,FIELD_FONT);
  UIManager.put("Button.font",BTN_FONT);
  UIManager.put("OptionPane.buttonFont",BTN_FONT);
  UIManager.put("TableHeader.font",HEAD_FONT);
  UIManager.put("TabbedPane.font",TAB_FONT);
 }
 static void styleButton(JButton b){
  b.setUI(new javax.swing.plaf.basic.BasicButtonUI()); // 避免 Windows 原生按钮把深色背景/白字吃掉
  b.setFont(BTN_FONT);
  b.setBackground(INK);
  b.setForeground(java.awt.Color.WHITE);
  b.setOpaque(true);
  b.setBorderPainted(false);
  b.setFocusPainted(false);
  b.setPreferredSize(new java.awt.Dimension(126,42));
 }
 static void styleField(JTextField f){
  f.setFont(FIELD_FONT);
  f.setBackground(PAPER);
  f.setForeground(INK);
  f.setCaretColor(INK);
  f.setBorder(new javax.swing.border.EmptyBorder(7,10,7,10));
 }
 static void styleLabel(JLabel l){l.setFont(FIELD_FONT);l.setForeground(INK);}
 static void styleTable(JTable t){
  t.setFont(FIELD_FONT);t.setBackground(PAPER);t.setForeground(INK);t.setRowHeight(36);
  t.setGridColor(new java.awt.Color(0xD9,0xD0,0xB8));
  t.setSelectionBackground(SELECT);t.setSelectionForeground(INK);
  var cell=new javax.swing.table.DefaultTableCellRenderer(){
   {setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
    setBorder(new javax.swing.border.EmptyBorder(4,9,4,9));}
   public java.awt.Component getTableCellRendererComponent(JTable table,Object value,boolean sel,boolean focus,int row,int col){
    super.getTableCellRendererComponent(table,value,sel,focus,row,col);
    setFont(FIELD_FONT);setForeground(INK);
    setBackground(sel?SELECT:(row%2==0?PAPER:ROW_ALT));
    return this;
   }
  };
  for(Class<?> k:new Class<?>[]{Object.class,Number.class,Boolean.class,java.util.Date.class})t.setDefaultRenderer(k,cell);
  var head=new javax.swing.table.DefaultTableCellRenderer(){
   {setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
    setBorder(new javax.swing.border.EmptyBorder(7,8,7,8));}
   public java.awt.Component getTableCellRendererComponent(JTable table,Object value,boolean sel,boolean focus,int row,int col){
    super.getTableCellRendererComponent(table,value,sel,focus,row,col);
    setFont(HEAD_FONT);setBackground(INK);setForeground(java.awt.Color.WHITE);
    return this;
   }
  };
  t.getTableHeader().setDefaultRenderer(head);
  t.getTableHeader().setPreferredSize(new java.awt.Dimension(t.getTableHeader().getPreferredSize().width,40));
  t.getTableHeader().setReorderingAllowed(false);
 }
 record Pick(String sql,int[] map){}
 static Pick pickFor(int i){
  return switch(i){
   case 0 -> new Pick("select w,title from works order by w",new int[]{0,1,-1,-1});
   case 1 -> new Pick("select b,w,vol,name,press,price,toc,active from book order by b",new int[]{0,1,2,3,4,5,6,7});
   case 2 -> new Pick("select b,n,low,shelf,name from inventory join book using(b) order by b",new int[]{0,1,2,3});
   case 3 -> new Pick("select sid,company,contact,phone,address from supplier order by sid",new int[]{0,1,2,3,4});
   case 4 -> new Pick("select b,sid,cost from offer order by b,sid",new int[]{0,1,2});
   case 5 -> new Pick("select h.b,h.qty,h.reason,h.sid,k.name from shortage h join book k using(b) order by h.b",new int[]{0,1,2,3});
   case 6 -> new Pick("select b,sid,1 as 建议数量,k.name,s.company from offer join book k using(b) join supplier s using(sid) order by b,sid",new int[]{0,1,2});
   case 7 -> new Pick("select p,qty-received as 剩余数量,b from purchase where received<qty order by p",new int[]{0,1});
   case 8 -> new Pick("select id,nick,balance from customer order by id",new int[]{0,-1});
   case 9 -> new Pick("select id,lv,quota,nick from customer order by id",new int[]{0,1,2});
   case 11 -> new Pick("select id,b,qty,reply from requests order by id,b",new int[]{0,1,3});
   case 12 -> new Pick("select q,topic,reply from inquiry order by q desc",new int[]{0,2});
   case 13 -> new Pick("select c.id,c.nick,s.sid,s.company from customer c join supplier s order by c.id,s.sid",new int[]{0,2});
   default -> null;
  };
 }
 // 通用点选弹窗：上表点记录，下面表单自动带入；也可直接改或手动新增
 static String[] pickDialog(JFrame parent,String title,String sql,int[] map,String[] labels){
  var model=new javax.swing.table.DefaultTableModel(){public boolean isCellEditable(int r,int c){return false;}};
  try(var db=open();var p=db.prepareStatement(sql);var r=p.executeQuery()){
   int n=r.getMetaData().getColumnCount();
   for(int x=1;x<=n;x++)model.addColumn(columnName(r.getMetaData().getColumnLabel(x)));
   while(r.next()){
    Object[] row=new Object[n];
    for(int x=0;x<n;x++)row[x]=r.getObject(x+1);
    model.addRow(row);
   }
  }catch(Exception ex){JOptionPane.showMessageDialog(parent,ex.getMessage(),"查询失败",JOptionPane.ERROR_MESSAGE);return null;}
  var d=new JDialog(parent,title,true);
  d.getContentPane().setBackground(CREAM);d.setLayout(new java.awt.BorderLayout(10,10));
  JLabel hint=new JLabel("提示：点选上方记录可自动填入下方表单；也可直接修改，或手动填写新记录");
  styleLabel(hint);hint.setBorder(new javax.swing.border.EmptyBorder(8,16,0,16));d.add(hint,"North");
  var t=new JTable(model);t.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
  t.setAutoCreateRowSorter(true);styleTable(t);
  if(model.getRowCount()>0)t.setRowSelectionInterval(0,0);
  d.add(new JScrollPane(t),"Center");
  var form=new JPanel(new java.awt.GridLayout(0,2,10,10));
  form.setBackground(PAPER);form.setBorder(new javax.swing.border.EmptyBorder(12,18,10,18));
  var fields=new JTextField[map.length];
  for(int j=0;j<map.length;j++){
   JLabel lab=new JLabel(labels[j]);styleLabel(lab);form.add(lab);
   fields[j]=new JTextField(22);styleField(fields[j]);form.add(fields[j]);
  }
  Runnable fill=()->{
   int row=t.getSelectedRow();if(row<0)return;
   int m=t.convertRowIndexToModel(row);
   for(int j=0;j<map.length;j++){
    if(map[j]<0||map[j]>=model.getColumnCount())continue;
    Object v=model.getValueAt(m,map[j]);fields[j].setText(v==null?"":String.valueOf(v));
   }
  };
  fill.run();
  t.getSelectionModel().addListSelectionListener(ev->{if(!ev.getValueIsAdjusting())fill.run();});
  var bottom=new JPanel(new java.awt.BorderLayout(8,8));bottom.setBackground(CREAM);
  bottom.add(form,"Center");
  var btns=new JPanel();btns.setBackground(CREAM);
  var ok=new JButton("确定");var cancel=new JButton("取消");styleButton(ok);styleButton(cancel);btns.add(ok);btns.add(cancel);
  bottom.add(btns,"South");d.add(bottom,"South");
  final String[][] out=new String[1][];
  ok.addActionListener(ev->{out[0]=Arrays.stream(fields).map(x->x.getText().trim()).toArray(String[]::new);d.dispose();});
  cancel.addActionListener(ev->d.dispose());
  d.setSize(1020,640);d.setLocationRelativeTo(parent);d.setVisible(true);
  return out[0];
 }
 // 整套书：可多选分册，书名自动拼成逗号分隔
 static String[] bundleDialog(JFrame parent,String[] labels){
  var model=new javax.swing.table.DefaultTableModel(new String[]{"书号","书名","出版社","定价"},0){
   public boolean isCellEditable(int r,int c){return false;}
  };
  try(var db=open();var p=db.prepareStatement("select b,name,press,price from book where active=1 order by b");var r=p.executeQuery()){
   while(r.next())model.addRow(new Object[]{r.getString(1),r.getString(2),r.getString(3),r.getBigDecimal(4)});
  }catch(Exception ex){JOptionPane.showMessageDialog(parent,ex.getMessage(),"查询失败",JOptionPane.ERROR_MESSAGE);return null;}
  var d=new JDialog(parent,"青叶书店 · 整套书设置",true);
  d.getContentPane().setBackground(CREAM);d.setLayout(new java.awt.BorderLayout(10,10));
  JLabel hint=new JLabel("提示：点选上方多册书，分册书名会自动填入；书名可手动修改");
  styleLabel(hint);hint.setBorder(new javax.swing.border.EmptyBorder(8,16,0,16));d.add(hint,"North");
  var t=new JTable(model);t.setSelectionMode(javax.swing.ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
  t.setAutoCreateRowSorter(true);styleTable(t);d.add(new JScrollPane(t),"Center");
  var form=new JPanel(new java.awt.GridLayout(0,2,10,10));
  form.setBackground(PAPER);form.setBorder(new javax.swing.border.EmptyBorder(12,18,10,18));
  JTextField id=new JTextField(20),parts=new JTextField(38);styleField(id);styleField(parts);
  JLabel l1=new JLabel(labels[0]),l2=new JLabel(labels[1]);styleLabel(l1);styleLabel(l2);
  form.add(l1);form.add(id);form.add(l2);form.add(parts);
  Runnable fill=()->{
   StringBuilder sb=new StringBuilder();
   for(int row:t.getSelectedRows()){
    int m=t.convertRowIndexToModel(row);
    if(sb.length()>0)sb.append("，");
    sb.append(model.getValueAt(m,1));
   }
   parts.setText(sb.toString());
  };
  t.getSelectionModel().addListSelectionListener(ev->{if(!ev.getValueIsAdjusting())fill.run();});
  var bottom=new JPanel(new java.awt.BorderLayout(8,8));bottom.setBackground(CREAM);bottom.add(form,"Center");
  var btns=new JPanel();btns.setBackground(CREAM);
  var ok=new JButton("确定");var cancel=new JButton("取消");styleButton(ok);styleButton(cancel);btns.add(ok);btns.add(cancel);
  bottom.add(btns,"South");d.add(bottom,"South");
  final String[][] out=new String[1][];
  ok.addActionListener(ev->{out[0]=new String[]{id.getText().trim(),parts.getText().trim()};d.dispose();});
  cancel.addActionListener(ev->d.dispose());
  d.setSize(900,600);d.setLocationRelativeTo(parent);d.setVisible(true);
  return out[0];
 }
 // 管理员登录，返回账号；三次失败或取消返回 null
 static String adminLogin(JFrame parent){
  JPanel p=new JPanel(new java.awt.GridLayout(2,2,10,14));p.setBorder(new javax.swing.border.EmptyBorder(20,22,14,22));p.setBackground(PAPER);
  JTextField user=new JTextField(16);JPasswordField pw=new JPasswordField(16);
  styleField(user);styleField(pw);
  JLabel l1=new JLabel("管理账号"),l2=new JLabel("登录密码");styleLabel(l1);styleLabel(l2);
  p.add(l1);p.add(user);p.add(l2);p.add(pw);
  for(int i=0;i<3;i++){
   int r=JOptionPane.showConfirmDialog(parent,p,"青叶书店 · 运营中心登录",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
   if(r!=JOptionPane.OK_OPTION)return null;
   String id=user.getText().trim();char[] pass=pw.getPassword();
   if(id.isEmpty()||pass.length==0){JOptionPane.showMessageDialog(parent,"请输入账号和密码","无法登录",JOptionPane.WARNING_MESSAGE);continue;}
   try(var db=open()){
    String salt=new Store(db).one("select salt from staff where id=?",id);
    if(hash(new String(pass),salt).equals(new Store(db).one("select digest from staff where id=?",id)))return id;
   }catch(Exception ignore){}
   JOptionPane.showMessageDialog(parent,"账号或密码不正确，还剩 "+(2-i)+" 次机会","登录失败",JOptionPane.ERROR_MESSAGE);
  }
  JOptionPane.showMessageDialog(parent,"连续三次失败，系统退出","登录失败",JOptionPane.ERROR_MESSAGE);
  return null;
 }
 static void desktop(){
  theme();
  if(adminLogin(null)==null)System.exit(0);
  JFrame f=new JFrame("青叶书店   /   运营中心");
  var tabs=new JTabbedPane();
  tabs.setFont(TAB_FONT);tabs.setBackground(CREAM);
  tabs.setBorder(new javax.swing.border.EmptyBorder(6,6,6,6));
  Runnable refresh=()->{
   int selected=tabs.getSelectedIndex();tabs.removeAll();
   try(var db=open()){
    for(String item:"书目 catalog,库存 inventory,供应商 supplier,供货 offer,缺书 shortage,采购 purchase,客户 customer,流水 ledger,订单 history,发货 shipment,需求 requests,询价 inquiry,套装 bundle_part,供应商新书 vendor_title".split(",")){
     String[] pair=item.split(" ");
     String sql=switch(pair[1]){
      case "shortage" -> "select h.b,k.name,k.press,h.sid,s.company,h.qty,h.reason,h.created from shortage h join book k using(b) left join supplier s on s.sid=h.sid";
      case "vendor_title" -> "select b,sid,w,name,press,price,cost,active from vendor_title join book using(b) join offer using(b,sid)";
      default -> "select * from "+pair[1];
     };
     try(var p=db.prepareStatement(sql);var r=p.executeQuery()){
      var m=new javax.swing.table.DefaultTableModel(){public boolean isCellEditable(int row,int col){return false;}};
      int n=r.getMetaData().getColumnCount();
      int status=-1;
      for(int x=1;x<=n;x++){
       String key=r.getMetaData().getColumnLabel(x);
       m.addColumn(columnName(key));
       if(key.equals("active"))status=x-1;
      }
      while(r.next()){
       Object[] row=new Object[n];
       for(int x=0;x<n;x++)row[x]=r.getObject(x+1);
       if(status>=0)row[status]=r.getBoolean(status+1)?"在售":"已下架";
       m.addRow(row);
      }
      var t=new JTable(m);t.setAutoCreateRowSorter(true);styleTable(t);
      tabs.addTab(pair[0],new JScrollPane(t));
     }
    }
    if(selected>=0)tabs.setSelectedIndex(selected);
   }catch(Exception ex){JOptionPane.showMessageDialog(f,ex.getMessage());}
  };
  var bar=new JPanel();
  for(int i=0;i<=actions.length;i++){
   int index=i;
   String[] labels=(i==actions.length?"刷新":actions[i]).split(" ");
   var button=new JButton(labels[0]);styleButton(button);bar.add(button);
   button.addActionListener(e->{
    if(index==actions.length){refresh.run();return;}
    if(index==10){shipDialog(f,refresh);return;}
    String[] a;
    if(index==14)a=bundleDialog(f,Arrays.copyOfRange(labels,1,labels.length));
    else{
     Pick pick=pickFor(index);
     if(pick==null){JOptionPane.showMessageDialog(f,"该功能暂不支持点选","提示",JOptionPane.INFORMATION_MESSAGE);return;}
     a=pickDialog(f,"青叶书店 · "+labels[0],pick.sql,pick.map,Arrays.copyOfRange(labels,1,labels.length));
    }
    if(a==null)return;
    try(var db=open()){
     db.setAutoCommit(false);
     try{
      for(int j=0;j<a.length;j++)if(a[j].isEmpty()&&!labels[j+1].endsWith("可选"))throw new Exception("请填写"+labels[j+1]);
      new Store(db).admin(index,a);db.commit();
     }catch(Exception ex){db.rollback();throw ex;}
     refresh.run();JOptionPane.showMessageDialog(f,"已完成");
    }catch(Exception ex){JOptionPane.showMessageDialog(f,ex.getMessage());}
   });
  }
  bar.setLayout(new java.awt.GridLayout(3,5,7,7));
  bar.setBackground(CREAM);bar.setBorder(new javax.swing.border.EmptyBorder(10,12,8,12));
  f.getContentPane().setBackground(CREAM);
  f.add(bar,"North");f.add(tabs);
  f.setSize(1440,820);f.setMinimumSize(new java.awt.Dimension(1180,700));
  f.setExtendedState(f.getExtendedState()|JFrame.MAXIMIZED_BOTH);
  f.setLocationRelativeTo(null);f.setDefaultCloseOperation(3);f.setVisible(true);refresh.run();
 }
 // 发货：点选待发货订单，带出订单/书号/可发数量，只填数量与运单号
 static void shipDialog(JFrame parent,Runnable refresh){
  var model=new javax.swing.table.DefaultTableModel(
    new String[]{"订单号","客户","书号","书名","订购","已发","可发","收货地址"},0){
   public boolean isCellEditable(int r,int c){return false;}
  };
  try(var db=open();var p=db.prepareStatement(
    "select o,id,b,name,d.qty,sent,d.qty-sent,addr from orders join detail d using(o) join book using(b) where sent<qty order by o desc");
    var r=p.executeQuery()){
   while(r.next())model.addRow(new Object[]{r.getInt(1),r.getString(2),r.getString(3),r.getString(4),r.getInt(5),r.getInt(6),r.getInt(7),r.getString(8)});
  }catch(Exception ex){JOptionPane.showMessageDialog(parent,ex.getMessage(),"查询失败",JOptionPane.ERROR_MESSAGE);return;}
  if(model.getRowCount()==0){JOptionPane.showMessageDialog(parent,"当前没有待发货的订单","发货",JOptionPane.INFORMATION_MESSAGE);return;}
  var d=new JDialog(parent,"青叶书店 · 选择订单发货",true);
  d.setLayout(new java.awt.BorderLayout(10,10));
  var t=new JTable(model);t.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
  t.setAutoCreateRowSorter(true);styleTable(t);
  d.add(new JScrollPane(t),"Center");
  var form=new JPanel(new java.awt.GridLayout(0,2,12,10));form.setBackground(PAPER);form.setBorder(new javax.swing.border.EmptyBorder(14,18,12,18));
  JTextField order=new JTextField(),book=new JTextField(),can=new JTextField(),qty=new JTextField(),track=new JTextField();
  for(JTextField x:new JTextField[]{order,book,can,qty,track})styleField(x);
  for(JTextField x:new JTextField[]{order,book,can})x.setEditable(false);
  JLabel l1=new JLabel("订单号（点选上表带出）"),l2=new JLabel("书号 / 可发数量"),l3=new JLabel("本次发货数量（留空=全部）"),l4=new JLabel("运单号（留空自动生成）");
  for(JLabel l:new JLabel[]{l1,l2,l3,l4})styleLabel(l);
  form.add(l1);form.add(order);form.add(l2);form.add(book);form.add(l3);form.add(qty);form.add(l4);form.add(track);
  var wrap=new JPanel(new java.awt.BorderLayout());wrap.setBackground(CREAM);wrap.add(form,"Center");
  var btns=new JPanel();btns.setBackground(CREAM);
  var ok=new JButton("确认发货");var cancel=new JButton("取消");styleButton(ok);styleButton(cancel);btns.add(ok);btns.add(cancel);
  wrap.add(btns,"South");d.add(wrap,"South");
  d.getContentPane().setBackground(CREAM);d.setSize(1120,620);d.setLocationRelativeTo(parent);
  t.getSelectionModel().addListSelectionListener(ev->{
   if(ev.getValueIsAdjusting())return;int row=t.getSelectedRow();if(row<0)return;
   int m=t.convertRowIndexToModel(row);
   order.setText(String.valueOf(model.getValueAt(m,0)));
   book.setText(String.valueOf(model.getValueAt(m,2)));
   can.setText(String.valueOf(model.getValueAt(m,6)));
   qty.setText(String.valueOf(model.getValueAt(m,6)));
  });
  cancel.addActionListener(ev->d.dispose());
  ok.addActionListener(ev->{
   if(order.getText().isEmpty()){JOptionPane.showMessageDialog(d,"请先点选一条待发货记录","发货",JOptionPane.WARNING_MESSAGE);return;}
   String o=order.getText(),b=book.getText();int left=Integer.parseInt(can.getText());
   int n;
   try{n=qty.getText().isBlank()?left:positive(qty.getText());}
   catch(Exception ex){JOptionPane.showMessageDialog(d,"发货数量必须是正整数","输入有误",JOptionPane.WARNING_MESSAGE);return;}
   if(n>left){JOptionPane.showMessageDialog(d,"发货数量不能超过可发数量 "+left,"输入有误",JOptionPane.WARNING_MESSAGE);return;}
   String tr=track.getText().trim();
   if(tr.isEmpty())tr="QY"+System.currentTimeMillis()%1000000000L;
   try(var db=open()){
    db.setAutoCommit(false);
    try{new Store(db).admin(10,o,b,String.valueOf(n),tr);db.commit();}
    catch(Exception ex){db.rollback();throw ex;}
   }catch(Exception ex){JOptionPane.showMessageDialog(d,ex.getMessage(),"发货失败",JOptionPane.ERROR_MESSAGE);return;}
   JOptionPane.showMessageDialog(d,"发货成功，运单号 "+tr,"完成",JOptionPane.INFORMATION_MESSAGE);
   refresh.run();d.dispose();
  });
  d.pack();d.setSize(920,560);d.setLocationRelativeTo(parent);d.setVisible(true);
 }

 static String esc(String v){return v==null?"":v.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("'","&#39;");}
 String table(String title,String sql,Object...args)throws Exception{
  StringBuilder h=new StringBuilder("<h2>"+title+"</h2><section><table><tr>");
  try(var p=prepare(sql,args);var r=p.executeQuery()){
   int n=r.getMetaData().getColumnCount();
   for(int i=1;i<=n;i++)h.append("<th>"+r.getMetaData().getColumnLabel(i)+"</th>");
   h.append("</tr>");
   while(r.next()){
    h.append("<tr>");
    for(int i=1;i<=n;i++)h.append("<td>"+esc(r.getString(i))+"</td>");
    h.append("</tr>");
   }
  }
  return h+"</table></section>";
 }
 static String form(String action,String labels){
  String h="<form method=post action='/'>";
  int i=0;
  if(!labels.isEmpty())for(String label:labels.split(" "))
   h+="<input name=f"+i+++" placeholder='"+label+"' "+(label.contains("密码")?"type=password ":"")+(label.contains("可选")?"":"required")+">";
  return h+"<button name=act value='"+action+"'>"+action+"</button></form>";
 }
 static final Map<String,String> sessions=new ConcurrentHashMap<>();
 static String decode(String s){return URLDecoder.decode(s,StandardCharsets.UTF_8);}
 static String asset(String file)throws java.io.IOException{
  return java.nio.file.Files.readString(java.nio.file.Path.of(file));
 }
 void seedBooks()throws Exception{
  if(!"1".equals(one("select get_lock('leaf_books.shelf',30)")))throw new SQLException("书目导入超时");
  c.setAutoCommit(false);
  try{
   Set<String> existing=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
   try(var p=prepare("select w from works union all select b from book");var r=p.executeQuery()){
    while(r.next())existing.add(r.getString(1));
   }
   String[] presses={"青叶出版","知行出版社","青山书局","星河书社"};
   int i=0;
   for(String row:asset("books.tsv").lines().toList()){
    String[] v=row.split(" +");
    String id="QY"+(101+i++);
    if(existing.contains(id))continue;
    run("insert into works values(?,?)",id,v[2]);
    run("insert into author values(?,1,?)",id,v[3]);
    run("insert into tags values(?,1,?),(?,2,?)",id,v[0],id,v[1]);
    run("insert into book values(?,?,1,?,?,?,?,1)",id,id,v[2],presses[i%4],v[4],v[5]);
    run("update inventory set n=?,shelf=? where b=?",12+i%20,"Q-"+i,id);
    run("insert into offer select ?,sid,round(?*0.6,2) from supplier where sid='S1'",id,v[4]);
   }
   c.commit();
  }catch(Exception ex){c.rollback();throw ex;}
  finally{c.setAutoCommit(true);one("select release_lock('leaf_books.shelf')");}
 }
 static void web(HttpExchange x)throws java.io.IOException{
  String h=asset("shop.html");
  String token=HttpCookieToken(x);
  String id=sessions.get(token);
  try(var db=open()){
   Store s=new Store(db);
   if(x.getRequestMethod().equals("POST")){
    Map<String,String> data=new HashMap<>();
    for(String part:new String(x.getRequestBody().readNBytes(16000),StandardCharsets.UTF_8).split("&")){
     String[] pair=part.split("=",2);data.put(pair[0],decode(pair[1]));
    }
    String a=data.get("f0"),b=data.get("f1"),act=data.get("act");
    db.setAutoCommit(false);
    try{
     if(act.equals("登录")||act.equals("注册")){
      if(a.isBlank()||b.isEmpty())throw new Exception("请输入账号和密码");
      if(act.equals("注册")){
       String salt=UUID.randomUUID().toString();
       s.run("insert into customer(id,nick,addr) values(?,?,?)",a,data.get("f2"),data.get("f3"));
       s.run("insert into auth values(?,?,?)",a,salt,hash(b,salt));
      }else{
       String salt=s.one("select salt from auth where id=?",a);
       if(!hash(b,salt).equals(s.one("select digest from auth where id=?",a)))throw new Exception("登录失败");
      }
      sessions.remove(token);token=UUID.randomUUID().toString();sessions.put(token,a);
      x.getResponseHeaders().add("Set-Cookie","leaf="+token+"; HttpOnly; SameSite=Strict; Path=/");
     }else if(id!=null)switch(act){
      case "发布新书" -> s.publish(id,a,b,data.get("f2"),data.get("f3"),data.get("f4"),data.get("f5"),data.get("f6"));
      case "发布供价" -> s.run("insert into offer(b,sid,cost) select ?,sid,? from vendor_login where id=? on duplicate key update cost=values(cost)",a,b,id);
      case "退出" -> sessions.remove(token);
      case "下单" -> s.order(id,a,b);
      case "缺书登记" -> s.need(id,a,positive(b));
      case "询价" -> s.run("insert into inquiry(id,topic) values(?,?)",id,a);
      case "充值余额" -> {
       if(!demoRecharge)throw new Exception("未开放模拟充值");
       s.recharge(id,a);
      }
      case "保存资料" -> s.run("update customer set nick=?,addr=? where id=?",a,b,id);
      case "修改密码" -> s.run("update auth set digest=? where id=?",hash(a,s.one("select salt from auth where id=?",id)),id);
     }
     db.commit();
    }catch(Exception ex){db.rollback();throw ex;}
    String next=switch(act){
     case "充值余额","保存资料","修改密码","发布供价","发布新书" -> "/account";
     case "下单" -> data.containsKey("cart")?"/orders?ordered":"/orders";
     case "缺书登记","询价" -> "/support";
     default -> "/";
    };
    x.getResponseHeaders().set("Location",next);x.sendResponseHeaders(303,-1);x.close();return;
   }
   String path=x.getRequestURI().getPath();
   if(path.equals("/stock")){
    StringBuilder j=new StringBuilder("{");
    try(var p=db.prepareStatement("select b,n from catalog where active=1");var r=p.executeQuery()){
     boolean first=true;
     while(r.next()){
      if(!first)j.append(',');
      first=false;
      j.append('"').append(r.getString(1)).append("\":").append(r.getInt(2));
     }
    }
    j.append('}');
    byte[] bytes=j.toString().getBytes(StandardCharsets.UTF_8);
    x.getResponseHeaders().set("Content-Type","application/json;charset=utf-8");
    x.getResponseHeaders().set("Cache-Control","no-store");
    x.sendResponseHeaders(200,bytes.length);x.getResponseBody().write(bytes);x.close();return;
   }
   h+=id==null?"<div id=auth>"+form("登录","用户名 密码")+form("注册","用户名 密码 姓名 收货地址")+"</div>":"<div id=welcome class=row>欢迎，"+esc(id)+"<a href=/account>账户充值</a>"+form("退出","")+"</div>";
   h+="<div hidden id=data>"+s.table("在售书目","select b,name,title,vol,price,n,writers,press,keywords,toc,(select group_concat(part order by pos separator '、') from bundle_part bp where bp.b=cat.b) from catalog cat where active=1 order by b")+"</div>";
   if(id!=null)switch(path){
    case "/checkout" -> {
     String rate=s.one("select rate from customer join credit using(lv) where id=?",id);
     h+="<div id=checkout data-rate='"+rate+"'><h2>确认订单</h2><strong>可用余额 "+s.available(id)+" 元</strong>　下单后立即扣款，含缺货预订。透支额度："+s.one("select case when lv=5 then '不限' when lv<3 then '0' else quota end from customer where id=?",id)+"。　<a href=/account>前往充值</a>"
       +form("下单","书号:数量，如B1:2,B2:1 收货地址（可选，默认使用资料地址）")+"</div>";
    }
    case "/account" -> {
    h+="<div id=account></div>"+s.table("我的账户","select nick 姓名,addr 地址,balance 余额,lv 等级,rate 结算比例,case when lv=5 then '不限' when lv<3 then '0' else quota end 透支额度 from customer join credit using(lv) where id=?",id);
    h+=demoRecharge?"""
      <form method="post" action="/">
       <label>充值金额（元） <input type="number" name="f0" min="0.01" step="0.01" required placeholder="例如 100.00"></label>
       <button name="act" value="充值余额">充值余额</button>
      </form>
      <small>课程模拟充值，提交后立即计入余额和账户流水，不涉及真实付款。</small>
      """:"<p>请联系店员办理充值。</p>";
    h+=form("保存资料","姓名 默认地址")+form("修改密码","新密码");
    h+=s.table("账户流水","select created 时间,delta 变动,after_balance 余额,o 订单号,s 旧版发货批次 from ledger where id=? order by t desc",id);
    if(!s.one("select count(*) from vendor_login where id=?",id).equals("0")){
     h+=s.table("我的供货目录","select b 书号,name 书名,press 出版社,cost 供价,if(active=1,'在售','未上架') 状态 from offer join vendor_login using(sid) join book using(b) where id=?",id)+form("发布供价","书号 供价")+"<h2>发布新书</h2>新书由店员确认后上架。已有书号请直接发布供价。"+form("发布新书","新书号 书名 作者逗号分隔 出版社 建议零售价 供价 关键词逗号分隔");
    }
    }
    case "/orders" -> {
    h+="<div id=orders></div>"+s.table("订单明细","select o 单号,created 时间,name 书名,qty 数量,subtotal 折后金额,sent 已发,state 状态,addr 地址 from history where id=? order by o desc",id);
    h+=s.table("物流","select s 批次,o 订单,b 书号,qty 数量,tracking 运单,amount 本批金额,shipment.created 时间 from shipment join orders using(o) where id=?",id);
    }
    case "/support" -> {
     h+="<h2>缺书登记</h2>"+form("缺书登记","书号 数量")+"<h2>图书询价</h2>"+form("询价","书名及版本");
    h+=s.table("缺书跟进","select b 书号,qty 数量,reply 回复 from requests where id=?",id)+s.table("询价记录","select topic 需求,reply 报价 from inquiry where id=?",id);
   }
   }
   if(id!=null&&Set.of("/account","/orders","/support","/checkout").contains(path))
    h+="<style>#storefront{display:none}</style>";
   h+=asset("home.html")+"<script>"+asset("shop.js")+"</script>";
  }catch(InsufficientBalance e){
   h+="<h2 role='alert'>余额不足，无法下单</h2><p>"+esc(e.getMessage())+"</p>"
      +"<a href='/account'>前往充值</a>　<a href='/'>返回书店</a>";
  }catch(SQLIntegrityConstraintViolationException e){h+="书号或资料重复，或关联信息无效。<a href=/account>返回个人中心</a>";
  }catch(Exception e){e.printStackTrace();h+="操作失败，请检查输入、账号或书号。<a href='/'>返回书店</a>";}
  byte[] bytes=h.getBytes(StandardCharsets.UTF_8);
  x.getResponseHeaders().set("Content-Type","text/html;charset=utf-8");
  x.getResponseHeaders().set("Cache-Control","no-store");
  x.sendResponseHeaders(200,bytes.length);x.getResponseBody().write(bytes);x.close();
 }
 static String HttpCookieToken(HttpExchange x){
  String raw=x.getRequestHeaders().getFirst("Cookie");
  if(raw!=null)for(String v:raw.split(";"))if(v.trim().startsWith("leaf="))return v.trim().substring(5);
  return "";
 }
 public static void main(String[] args)throws Exception{
  try(var db=open()){Store store=new Store(db);store.upgradePayment();store.seedBooks();}
  if(args.length>0&&args[0].equals("admin")){SwingUtilities.invokeLater(Store::desktop);return;}
  var server=HttpServer.create(new InetSocketAddress(env("WEB_BIND","127.0.0.1"),Integer.parseInt(env("WEB_PORT","8080"))),0);
  server.createContext("/",Store::web);server.setExecutor(Executors.newFixedThreadPool(8));server.start();
  System.out.println("http://127.0.0.1:"+server.getAddress().getPort()+"/");
 }
}




