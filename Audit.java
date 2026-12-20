import java.sql.*;
import java.util.UUID;

// Run only against a disposable copy. Rows roll back, auto-increment counters may advance.
public class Audit extends Store {
 interface Action { void run() throws Exception; }
 Audit(Connection db){super(db);}
 void reject(Action a)throws Exception{
  Savepoint sp=c.setSavepoint();
  try{a.run();throw new AssertionError("unexpected success");}
  catch(SQLException|InsufficientBalance expected){System.out.println("Rejected: "+expected.getMessage());}
  finally{c.rollback(sp);}
 }
 void check(String sql,String expected,Object...args)throws Exception{
  String actual=one(sql,args);
  if(!expected.equals(actual))throw new AssertionError(sql+" got "+actual);
 }
 void test()throws Exception{
  String k="T"+UUID.randomUUID().toString().substring(0,8),b=k+"A",d=k+"B";
  admin(0,k,"读本","甲,乙,丙,丁","一,二,三,四,五,六,七,八,九,十");
  reject(()->admin(0,k,"读本","甲,乙,丙,丁,戊","一"));
  reject(()->admin(0,k,"读本","甲","1,2,3,4,5,6,7,8,9,10,11"));
  admin(1,b,k,"1","上册","甲社","101","第一章","1");
  admin(1,b,k,"1","上册","甲社","100","第一章","1");
  admin(1,d,k,"2","下册","甲社","50","第二章","1");
  check("select count(*) from catalog where w=? and writers='甲,乙,丙,丁'","2",k);
  Savepoint sp=c.setSavepoint();
  reject(()->admin(1,k+"C",k,"1","冲突","甲社","80","章","1"));
  check("select name from book where b=?","上册",b);
  c.rollback(sp);
  admin(3,k,"甲商","甲","1","武汉");admin(3,d,"乙商","乙","2","杭州");
  admin(4,b,k,"60");admin(4,b,d,"61");
  check("select count(*) from offer where b=?","2",b);
  admin(2,b,"1","3","A01");admin(2,b,"1","3","A01");
  check("select count(*) from shortage where b=? and qty=2","1",b);
  admin(5,b,"5","补货");
  run("insert into customer(id,nick,addr) values(?,'读者','杭州')",k);
  need(k,b,5);need(k,b,5);
  check("select count(*) from requests where id=?","1",k);
  admin(6,b,k,"5");String p=one("select last_insert_id()");
  admin(7,p,"2");reject(()->admin(7,p,"4"));admin(7,p,"3");
  check("select n from inventory where b=?","6",b);
  check("select count(*) from shortage where b=?","0",b);
  check("select reply from requests where id=?","已到货，请联系书店",k);
  admin(13,k,d);check("select sid from vendor_login where id=?",d,k);
  publish(k,k+"N","供应商新书","甲","甲社","80","42","经济,金融");
  check("select active from book where b=?","0",k+"N");
  admin(14,b,"第一册,第二册");
  check("select count(*) from bundle_part where b=?","2",b);
  for(int i=1;i<=5;i++){
   admin(9,k,""+i,"100");
   Savepoint creditTest=c.setSavepoint();
   if(i<=2)reject(()->order(k,b+":1",""));
   else{
    order(k,b+":1","");
    check("select balance from customer where id=?",new String[]{"","","","-85.00","-80.00","-75.00"}[i],k);
    if(i<5)reject(()->order(k,b+":1",""));
    else order(k,b+":2","");
   }
   c.rollback(creditTest);
   Savepoint before=c.setSavepoint();
   recharge(k,"100");
   order(k,b+":1","");
   check("select balance from customer where id=?",new String[]{"","10.00","15.00","15.00","20.00","25.00"}[i],k);
   c.rollback(before);
  }
  Savepoint partial=c.setSavepoint();
  admin(2,b,"8","2","A01");
  order(k,b+":10","");
  admin(6,b,k,"2");
  String po=one("select last_insert_id()");
  admin(7,po,"1");
  check("select qty from shortage where b=?","1",b);
  admin(7,po,"1");
  check("select count(*) from shortage where b=?","0",b);
  c.rollback(partial);
  admin(2,d,"0","0","A02");
  admin(9,k,"1","0");admin(8,k,"300");
  reject(()->order(k,"absent-"+k+":1",""));
  order(k,b+":2,"+d+":1","");
  String o=one("select o from orders where id=?",k);
  check("select balance from customer where id=?","75.00",k);
  check("select qty from shortage where b=?","1",d);
  reject(()->admin(10,o,d,"1","X"));
  admin(10,o,b,"1","X1");
  check("select state from history where o=? and b=?","部分发货",o,b);
  reject(()->admin(10,o,b,"2","X2"));
  admin(10,o,b,"1","X3");
  check("select balance from customer where id=?","75.00",k);
  check("select count(*) from shipment where o=?","2",o);
  admin(2,d,"1","0","A02");
  admin(10,o,d,"1","X4");
  check("select count(*) from history where o=? and state='已发完'","2",o);
  System.out.println("Audit assertions passed");
 }
 public static void main(String[] args)throws Exception{
  try(Connection db=open()){
   db.setAutoCommit(false);
   try{new Audit(db).test();}finally{db.rollback();}
  }
 }
}
