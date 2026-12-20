import java.sql.*;
public class Check {
 public static void main(String[] args)throws Exception{
  try(var db=Store.open()){
   new Store(db).upgradePayment();
   db.setAutoCommit(false);
   Store s=new Store(db);
   try{
    s.run("insert into customer(id,nick,addr) values('test981','读者','地址')");
    try{s.order("test981","B1:2,B2:1","");throw new Error();}catch(Store.InsufficientBalance expected){}
    if(!s.one("select count(*) from orders where id='test981'").equals("0"))throw new Error();
    for(String v:new String[]{"0","-1","1.001","1e5"}){
     try{s.recharge("test981",v);throw new Error();}catch(IllegalArgumentException expected){}
    }
    s.recharge("test981","100.25");
    if(!s.one("select after_balance from ledger where id='test981' and delta=100.25").equals("100.25"))throw new Error();
    s.admin(8,"test981","51.75");
    s.order("test981","B1:2,B2:1","");
    String o=s.one("select o from orders where id='test981'");
    if(!s.one("select balance from customer where id='test981'").equals("0.98"))throw new Error("未立即扣款");
    if(!s.one("select delta from ledger where o=?",o).equals("-151.02"))throw new Error("订单流水错误");
    try{s.order("test981","B2:1","");throw new Error();}catch(Store.InsufficientBalance expected){}
    if(!s.available("test981").toString().equals("0.98"))throw new Error();
    s.admin(6,"B2","S1","5");
    s.admin(7,s.one("select last_insert_id()"),"5");
    for(String b:new String[]{"B1","B1","B2"})s.admin(10,o,b,"1","X");
    if(!s.one("select balance from customer where id='test981'").equals("0.98"))throw new Error();
    if(!s.one("select count(*) from ledger where id='test981' and delta<0").equals("1"))throw new Error("重复扣款");
    System.out.println("PASS");
   }finally{db.rollback();}
  }
 }
}

