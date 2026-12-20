create database leaf_books character set utf8mb4;
use leaf_books;
create table credit(lv int primary key,rate decimal(3,2));
insert into credit values(1,.90),(2,.85),(3,.85),(4,.80),(5,.75);
create table customer(id varchar(40) primary key,nick varchar(80),addr varchar(255),balance decimal(16,2) default 0,lv int default 1,quota decimal(12,2) default 0 check(quota>=0),foreign key(lv) references credit(lv));
create table auth(id varchar(40) primary key,salt varchar(64),digest varchar(100),foreign key(id) references customer(id));
create table supplier(sid varchar(40) primary key,company varchar(120),phone varchar(40),address varchar(255),contact varchar(150));
create table works(w varchar(30) primary key,title varchar(120),index(title));
create table author(w varchar(30),pos int check(pos between 1 and 4),person varchar(80),primary key(w,pos),unique(w,person),foreign key(w) references works(w));
create table tags(w varchar(30),pos int check(pos between 1 and 10),tag varchar(60),primary key(w,pos),unique(w,tag),foreign key(w) references works(w));
create table book(b varchar(30) primary key,w varchar(30),vol int check(vol>0),name varchar(120),press varchar(100),price decimal(10,2) check(price>0),toc text,active int default 1 check(active in(0,1)),unique(w,vol),foreign key(w) references works(w));
create table inventory(b varchar(30) primary key,n int default 0 check(n>=0),low int default 2 check(low>=0),shelf varchar(50),foreign key(b) references book(b));
create table offer(b varchar(30),sid varchar(40),cost decimal(10,2) check(cost>0),primary key(b,sid),foreign key(b) references book(b),foreign key(sid) references supplier(sid));
create table shortage(b varchar(30) primary key,manual_qty int not null default 0,sid varchar(40),foreign key(b,sid) references offer(b,sid),qty int check(qty>0),reason varchar(80),created timestamp default current_timestamp,foreign key(b) references book(b));
create table requests(id varchar(40),b varchar(30),qty int check(qty>0),reply varchar(255) default '待回复',primary key(id,b),foreign key(id) references customer(id),foreign key(b) references book(b));
create table inquiry(q int auto_increment primary key,id varchar(40),topic varchar(200),reply varchar(255) default '待报价',foreign key(id) references customer(id));
create table purchase(p int auto_increment primary key,b varchar(30),sid varchar(40),qty int check(qty>0),cost decimal(10,2),received int default 0,created timestamp default current_timestamp,foreign key(b,sid) references offer(b,sid));
create table orders(o int auto_increment primary key,id varchar(40),addr varchar(255),rate decimal(3,2),created timestamp default current_timestamp,foreign key(id) references customer(id));
create table detail(o int,b varchar(30),qty int check(qty>0),unit decimal(10,2),sent int default 0,check(sent between 0 and qty),primary key(o,b),foreign key(o) references orders(o),foreign key(b) references book(b));
create table shipment(s int auto_increment primary key,o int,b varchar(30),qty int check(qty>0),tracking varchar(100),amount decimal(16,2),created timestamp default current_timestamp,foreign key(o,b) references detail(o,b));
create table ledger(t int auto_increment primary key,id varchar(40),delta decimal(16,2),after_balance decimal(16,2),s int unique,o int unique,foreign key(o) references orders(o),created timestamp default current_timestamp,foreign key(id) references customer(id),foreign key(s) references shipment(s));
create table if not exists bundle_part(b varchar(30),pos int,part varchar(120) not null,primary key(b,pos),foreign key(b) references book(b));
create table if not exists vendor_title(b varchar(30) primary key,sid varchar(40),foreign key(b,sid) references offer(b,sid));
create view catalog as select b,w,title,vol,name,press,price,n,toc,active,
(select group_concat(person order by pos) from author a where a.w=k.w) writers,
(select group_concat(tag order by pos) from tags a where a.w=k.w) keywords
from book k join works using(w) join inventory using(b);
create view history as select id,o,created,addr,b,name,d.qty,unit,rate,round(unit*d.qty*rate,2) subtotal,sent,case when sent=0 then '待发货' when sent=d.qty then '已发完' else '部分发货' end state from orders join detail d using(o) join book using(b);
create trigger init_stock after insert on book for each row insert into inventory(b) values(new.b);
delimiter //
create trigger warn_stock after update on inventory for each row
begin
 declare demand int default 0;
 declare gap int default 0;
 select coalesce(sum(qty-sent),0) into demand from detail where b=new.b;
 set gap=greatest(0,new.low-new.n,demand-new.n);
 if new.n>old.n then
  update shortage set manual_qty=greatest(0,manual_qty-(new.n-old.n)) where b=new.b;
 end if;
 delete from shortage where b=new.b and gap=0 and manual_qty=0;
 update shortage set qty=greatest(manual_qty,gap) where b=new.b;
 if gap>0 then
  insert into shortage(b,qty,reason) values(new.b,gap,if(demand>new.n,'订单缺货','库存预警'))
  on duplicate key update qty=greatest(qty,gap);
 end if;
 if new.n>old.n and not exists(select 1 from shortage where b=new.b) then
  update requests set reply='已到货，请联系书店' where b=new.b and reply='待回复';
 end if;
end//
create trigger warn_new after insert on inventory for each row
begin
 if new.low>new.n then
  insert into shortage(b,qty,reason) values(new.b,new.low-new.n,'库存预警');
 end if;
end//
create procedure ship(in po int,in pb varchar(30),in num int,in track varchar(100))
begin
 declare prepaid boolean;
 declare uid varchar(40);
 declare paid,bal,lim decimal(16,2);
 declare level_no,remain,serial_no int;
 select id,qty-sent,round(unit*(sent+num)*rate,2)-round(unit*sent*rate,2),balance,lv,quota
 into uid,remain,paid,bal,level_no,lim from orders join detail using(o) join customer using(id) where o=po and b=pb for update;
 if uid is null or num<1 or num>remain then signal sqlstate '45000' set message_text='订单或数量错误'; end if;
 select exists(select 1 from ledger where o=po) into prepaid;
 if not prepaid and level_no<5 and bal-paid < -if(level_no<3,0,lim) then signal sqlstate '45000' set message_text='余额或信用额度不足'; end if;
 update detail set sent=sent+num where o=po and b=pb;
 update inventory set n=n-num where b=pb and n>=num;
 if row_count()<>1 then signal sqlstate '45000' set message_text='库存不足'; end if;
 if not prepaid then
  update customer set balance=balance-paid where id=uid;
 end if;
 insert into shipment(o,b,qty,tracking,amount) values(po,pb,num,track,paid);
 if not prepaid then
  set serial_no=last_insert_id();
 insert into ledger(id,delta,after_balance,s) values(uid,-paid,bal-paid,serial_no);
 end if;
end//
delimiter ;
insert into works values('W1','数据库系统原理'),('W2','Java 编程实践');
insert into author values('W1',1,'陈林'),('W2',1,'张明');
insert into tags values('W1',1,'MySQL'),('W2',1,'JDBC');
insert into book values('B1','W1',1,'数据库系统原理','知行出版社',59.90,'关系模型 / SQL / 事务',1),('B2','W2',1,'Java 编程实践','知行出版社',48,'集合 / JDBC',1);
update inventory set n=if(b='B1',12,0),shelf='A01';
insert into supplier(sid,contact) values('S1','示例供货商');
insert into offer values('B1','S1',30),('B2','S1',25);
create table vendor_login(id varchar(40) primary key,sid varchar(40),foreign key(id) references customer(id),foreign key(sid) references supplier(sid));
create table if not exists staff(id varchar(40) primary key,name varchar(80),salt varchar(64),digest varchar(100),role varchar(20) default '管理员');
