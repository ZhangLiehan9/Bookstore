# Bookstore

## 新版网页与书目

打包时保留 Store.java、Check.java、run.ps1、schema.sql、books.tsv、shop.html、home.html、shop.js，放在同一目录。启动时自动导入 39 本课程演示书，编号 QY101 至 QY139 按行分配，请勿调整已有行顺序。书价、出版社、目录和部分书目为模拟数据。已有编号会跳过。首两个关键词表示大类和小类。购物车保存在当前浏览器，结算时核对书目和金额后点击下单。编辑推荐由书店预选，与销量无关。

## 原附网页脚本

~~~javascript
const $=id=>document.getElementById(id), main=document.querySelector('main')
document.body.append(main)
const auth=$('auth'), logged=!auth, modal=$('modal'), panel=$('panel')
const safe=x=>String(x).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
function pop(html){panel.innerHTML=html;modal.showModal()}
$('close').onclick=()=>modal.close()
function login(i=0){
 pop('<h2>'+(i?'注册青叶账号':'登录青叶书店')+'</h2>'+auth.querySelectorAll('form')[i].outerHTML+'<button class="plain" onclick="login('+(1-i)+')">'+(i?'已有账号？去登录':'免费注册')+'</button>')
}
if(logged)$('user').append($('welcome'))
else{
 $('user').innerHTML='欢迎来到青叶书店　<button onclick="login()">请登录</button><button onclick="login(1)">免费注册</button>'
 document.querySelectorAll('.top a').forEach(a=>a.onclick=e=>{e.preventDefault();login()})
}
const books=Array.from(document.querySelectorAll('#data tr')).slice(1).map((tr,i)=>{
 const [id,title,work,vol,price,stock,author,press,tags,toc]=Array.from(tr.cells,c=>c.textContent)
 const [cat,sub]=/^QY[0-9]+$/.test(id)?tags.split(','):['B1','B2'].includes(id)?['计算机',id==='B1'?'数据库':'编程']:['其他图书','']
 return {i,id,title,work,vol,price,stock,author,press,tags,toc,cat,sub}
})
const colors=['#f0e6cf #1f514c #cb5638','#204f5b #f6d99a #d96644','#d26743 #fff0d4 #742f28','#e6d4b4 #473337 #986055','#97b7b1 #163e45 #f8e9bc','#333449 #ffe1bd #b75039','#ecd7d0 #692a3a #d37961','#efe6cf #28496a #80a39d']
function cover(b){
 const [p,t,s]=colors[(b.i+Math.floor(b.i/8))%colors.length].split(' ')
 return '<span class="cover v'+b.i%4+'" style="--paper:'+p+';--ink:'+t+';--sun:'+s+'">'+safe(b.title)+'</span>'
}
function display(list,title){
 $('listTitle').textContent=title+' · '+list.length+' 本'
 $('grid').innerHTML=list.map(b=>`<article class="card"><button class="plain" onclick="detail(${b.i})">${cover(b)}<strong>${safe(b.title)}</strong><small>${safe(b.author)} · ${safe(b.sub||b.cat)}</small></button><footer>¥${b.price}<button onclick="add(${b.i})">${+b.stock?'加入购物车':'预订'}</button></footer></article>`).join('')||'<p>未找到图书，请更换关键词或提交询价。</p>'
}
function browse(cat,sub){
 $('search').elements[0].value=''
 display(books.filter(b=>!cat||b.cat===cat&&(!sub||b.sub===sub)),sub||cat||'全部图书')
 $('shelf').scrollIntoView()
}
for(const cat of new Set(books.map(b=>b.cat))){
 const row=document.createElement('div')
 for(const sub of ['',...new Set(books.filter(b=>b.cat===cat&&b.sub).map(b=>b.sub))].slice(0,4)){
  const btn=document.createElement('button');btn.textContent=sub||cat;btn.onclick=()=>browse(cat,sub);row.append(btn)
 }
 $('cats').append(row)
}
document.querySelectorAll('[data-cat]').forEach(a=>a.onclick=()=>browse(a.dataset.cat))
$('search').onsubmit=e=>{
 e.preventDefault()
 const term=e.target.elements[0].value.trim().toLowerCase()
 display(books.filter(b=>[b.title,b.work,b.author,b.press,b.id,b.cat,b.tags].join(' ').toLowerCase().includes(term)),term?'搜索结果':'全部图书')
 $('shelf').scrollIntoView()
}
const slides=[['文学艺术','山河入卷','循着文字，走进沈从文的湘西','#dc6945'],['生活休闲','人间有味','从一桌家常菜，到山水之间','#d69935'],['人文社科','回望千年','读史、识人，重访古人的世界','#bc5145']]
let current=0
function slide(step){
 current=(current+step+slides.length)%slides.length
 const [cat,title,text,color]=slides[current]
 $('label').textContent='青叶选读  /  '+cat;$('headline').textContent=title;$('subtitle').textContent=text
 $('sun').setAttribute('fill',color);$('page').textContent='0'+(current+1)+' / 03';$('explore').onclick=()=>browse(cat)
}
slide(0)
const picks=['边城','小王子','乡土中国','时间简史','随园食单','苏东坡传','算法图解','史记选读','朝花夕拾','几何原本','飞鸟集','中国建筑史'].map(t=>books.find(b=>b.title===t)).filter(Boolean)
picks.slice(0,7).forEach((b,i)=>$('rank').insertAdjacentHTML('beforeend',`<button onclick="detail(${b.i})"><em>0${i+1}</em><span>${safe(b.title)}</span><b>¥${b.price}</b></button>`))
display([...new Set([...picks,...books])],'精选好书')
function detail(i){
 const b=books[i]
 pop(cover(b)+'<h2>'+safe(b.title)+'</h2><p>'+safe(b.author+' 著　'+b.press)+'</p><p>'+safe(b.id+' · 第'+b.vol+'册 · '+b.tags)+'</p><p>目录　'+safe(b.toc)+'</p><p>库存 '+b.stock+' 册　定价 ¥'+b.price+'</p><button onclick="add('+i+')">加入购物车</button>')
}
const key='leaf.cart.'+(logged?$('welcome').firstChild.textContent:'guest')
let cart=JSON.parse(localStorage.getItem(key)||'{}')
function lines(){return books.filter(b=>Object.hasOwn(cart,b.id)&&cart[b.id]>0)}
function save(){localStorage.setItem(key,JSON.stringify(cart));$('count').textContent=lines().reduce((n,b)=>n+cart[b.id],0)}
if(location.search==='?ordered'){cart={};history.replaceState(null,'','/#orders')}
save()
function add(i){const id=books[i].id;cart[id]=(Number(cart[id])||0)+1;save();showCart()}
function change(i,n){cart[books[i].id]=Math.max(0,Math.floor(n));save();showCart()}
function showCart(){
 const list=lines()
 pop('<h2>购物车</h2>'+list.map(b=>`<div class="line"><span>${safe(b.title)} ¥${b.price}</span><input aria-label="数量" type="number" min="1" value="${+cart[b.id]}" onchange="change(${b.i},+this.value)"><button class="plain" onclick="change(${b.i},0)">移除</button></div>`).join('')+(list.length?'<p>定价合计 ¥'+list.reduce((n,b)=>n+b.price*cart[b.id],0).toFixed(2)+'</p>':'<p>购物车还是空的</p>')+'<button onclick="modal.close()">继续选书</button> '+(list.length?'<button onclick="checkoutCart()">去结算</button>':''))
}
function checkoutCart(){
 if(!logged){login();return}
 modal.close()
 const field=$('checkout').querySelector('input')
 if(!field.form.querySelector('[name=cart]'))field.form.insertAdjacentHTML('beforeend','<input type="hidden" name="cart" value="1">')
 field.oninput=()=>field.form.querySelector('[name=cart]')?.remove()
 field.value=lines().map(b=>b.id+':'+cart[b.id]).join(',')
 field.dispatchEvent(new Event('change'))
 $('checkout').scrollIntoView()
}
if(logged){
 const field=$('checkout').querySelector('input')
 const summary=document.createElement('section')
 summary.style.padding='14px'
 const rate=Number(document.querySelector('#account + h2 + section tr:nth-child(2) td:nth-child(5)').textContent)
 field.form.before(summary)
 function review(){
  summary.hidden=!field.value
  if(!field.value)return
  let total=0
  const rows=[]
  for(const part of field.value.split(',')){
   const [code,qty]=part.trim().split(':')
   const book=books.find(b=>b.id.toLowerCase()===code.toLowerCase())
   if(!book||!Number.isSafeInteger(+qty)||+qty<=0){summary.textContent='请填写正确的书号和数量';return}
   const cents=Math.round(Math.round(book.price*100)*Math.round(rate*100)*qty/100)
   total+=cents
   rows.push(safe(book.title)+' × '+Number(qty)+'　¥'+(cents/100).toFixed(2)+(book.stock*1<qty?'（需预订）':''))
  }
  summary.innerHTML=rows.join('<br>')+'<hr><b>折后应付　¥'+(total/100).toFixed(2)+'</b>'
 }
 field.addEventListener('input',review)
 field.addEventListener('change',review)
 review()
 const guest=JSON.parse(localStorage.getItem('leaf.cart.guest')||'{}')
 if(Object.keys(guest).length){cart={...guest,...cart};localStorage.removeItem('leaf.cart.guest');save()}
}
if(location.hash)document.getElementById(location.hash.slice(1))?.scrollIntoView()
~~~
