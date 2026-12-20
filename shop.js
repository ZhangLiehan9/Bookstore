const $=id=>document.getElementById(id), main=document.querySelector('main')
document.body.append(main)
const auth=$('auth'), logged=!auth, modal=$('modal'), panel=$('panel')
const safe=x=>String(x).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
function pop(html){panel.innerHTML=html;modal.showModal()}
$('close').onclick=()=>modal.close()
modal.addEventListener('close',()=>{openDetail=null})
function login(i=0){
 const head='<div class="pop-head"><span class="pop-ico">'+(i?'册':'入')+'</span><div><h2>'+(i?'注册青叶账号':'登录青叶书店')+'</h2><p>'+(i?'建个账号，下单、查订单、看流水都方便':'欢迎回来，登录后继续选书')+'</p></div></div>'
 const foot='<div class="pop-foot"><button class="plain" onclick="login('+(1-i)+')">'+(i?'已有账号？去登录':'还没有账号？免费注册')+'</button></div>'
 pop(head+auth.querySelectorAll('form')[i].outerHTML+foot)
}
if(logged)$('user').append($('welcome'))
else{
 $('user').innerHTML='欢迎来到青叶书店　<button onclick="login()">请登录</button><button onclick="login(1)">免费注册</button>'
 document.querySelectorAll('.top a').forEach(a=>a.onclick=e=>{e.preventDefault();login()})
}
const books=Array.from(document.querySelectorAll('#data tr')).slice(1).map((tr,i)=>{
 const [id,title,work,vol,price,stock,author,press,tags,toc,parts]=Array.from(tr.cells,c=>c.textContent)
 const [cat,sub]=/^QY[0-9]+$/.test(id)?tags.split(','):['B1','B2'].includes(id)?['计算机',id==='B1'?'数据库':'编程']:['其他图书','']
 return {i,id,title,work,vol,price,stock,author,press,tags,toc,parts,cat,sub}
})
const colors=['#f0e6cf #1f514c #cb5638','#204f5b #f6d99a #d96644','#d26743 #fff0d4 #742f28','#e6d4b4 #473337 #986055','#97b7b1 #163e45 #f8e9bc','#333449 #ffe1bd #b75039','#ecd7d0 #692a3a #d37961','#efe6cf #28496a #80a39d']
function cover(b){
 const [p,t,s]=colors[(b.i+Math.floor(b.i/8))%colors.length].split(' ')
 return '<span class="cover v'+b.i%4+'" style="--paper:'+p+';--ink:'+t+';--sun:'+s+'">'+safe(b.title)+'</span>'
}
let shownList=null,shownTitle=''
function display(list,title){
 shownList=list;shownTitle=title
 $('listTitle').textContent=title+' · '+list.length+' 本'
 $('grid').innerHTML=list.map(cardHtml).join('')||'<p>没有找到，是否需要书店报价？<button onclick="askPrice()">提交询价</button></p>'
}
function cardHtml(b){
 return `<article class="card" data-book="${b.id}"><button class="plain" onclick="detail(${b.i})">${cover(b)}<strong>${safe(b.title)}</strong><small>${safe(b.author)} · ${safe(b.sub||b.cat)}</small></button><footer>¥${b.price}<button onclick="add(${b.i})">${+b.stock?'加入购物车':'预订'}</button></footer></article>`
}
function markNav(cat){
 const navHome=document.querySelector('nav a[href="/"]')
 document.querySelectorAll('nav a[data-cat]').forEach(a=>a.classList.toggle('active',!!cat&&a.dataset.cat===cat))
 if(navHome)navHome.classList.toggle('active',!cat)
}
function browse(cat,sub){
 if(location.pathname!=='/') {location.href='/?cat='+encodeURIComponent(cat||'');return}
 $('search').elements[0].value=''
 display(books.filter(b=>!cat||b.cat===cat&&(!sub||b.sub===sub)),sub||cat||'全部图书')
 markNav(cat)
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
 if(location.pathname!=='/'){location.href='/?q='+encodeURIComponent(term);return}
 display(books.filter(b=>[b.title,b.work,b.author,b.press,b.id,b.cat,b.tags,b.parts].join(' ').toLowerCase().includes(term)),term?'搜索结果':'全部图书')
 $('shelf').scrollIntoView()
}
const slides=[
 {cat:'文学艺术',title:'山河入卷',text:'循着文字，走进沈从文的湘西',color:'#dc6945',book:'边城'},
 {cat:'生活休闲',title:'人间有味',text:'从一桌家常菜，到山水之间',color:'#d69935',book:'随园食单'},
 {cat:'人文社科',title:'回望千年',text:'读史、识人，重访古人的世界',color:'#bc5145',book:'乡土中国'}
]
let current=0,autoTimer=null
function slide(step){
 current=(current+step+slides.length)%slides.length
 const s=slides[current]
 $('label').textContent='青叶选读  /  '+s.cat;$('headline').textContent=s.title;$('subtitle').textContent=s.text
 $('sun').setAttribute('fill',s.color);$('page').textContent='0'+(current+1)+' / 0'+slides.length;$('explore').onclick=()=>browse(s.cat)
 $('dots').innerHTML=slides.map((_,i)=>'<i class="'+(i===current?'on':'')+'" onclick="slide('+(i-current)+')"></i>').join('')
 const feat=books.find(b=>b.title===s.book)
 if(feat)$('featured').innerHTML='<div class="ft">本期主打 · '+safe(s.cat)+'</div><div class="fb">'+cover(feat)+'<div><strong>'+safe(feat.title)+'</strong><small>'+safe(feat.author)+'</small><div class="fp">¥'+feat.price+'</div></div></div><div class="fa"><button onclick="add('+feat.i+')">加入购物车</button><button class="view" onclick="detail('+feat.i+')">查看详情</button></div>'
}
function toggleAuto(){
 if(autoTimer){clearInterval(autoTimer);autoTimer=null;$('pauseBtn').textContent='▶ 继续'}
 else{autoTimer=setInterval(()=>slide(1),4500);$('pauseBtn').textContent='❚❚ 暂停'}
}
function pauseChat(){
 const list=$('rank');const paused=list.dataset.paused==='1'
 if(paused){list.dataset.paused='0';startChat();document.querySelector('.chatpause').textContent='暂停'}
 else{list.dataset.paused='1';stopChat();document.querySelector('.chatpause').textContent='继续'}
}
slide(0);toggleAuto()
const picks=['边城','小王子','乡土中国','时间简史','随园食单','苏东坡传','算法图解','史记选读','朝花夕拾','几何原本','飞鸟集','中国建筑史'].map(t=>books.find(b=>b.title===t)).filter(Boolean)
const chatLines=['读完这本，像在湘西住了一个夏天。','适合睡前翻几页，烟火气很足。','想了解中国传统，从这本入门刚好。','这本我们店员自己先读哭了。','周末读书会选了它，讨论很热烈。','搭配上一本一起读，收获更大。','很多人问的第一本书，就是它。']
let chatTimer=null,chatStep=0
function renderChat(){
 const b=picks[chatStep%picks.length],line=chatLines[chatStep%chatLines.length],who=['店员·青禾','店员·墨白','店员·阿橘'][chatStep%3]
 return '<div class="chat-msg"><span class="av">'+who.slice(-1)+'</span><div class="body"><div class="who"><b>'+who+'</b>推荐</div><div class="txt" onclick="detail('+b.i+')">'+safe(line)+'　《'+safe(b.title)+'》</div><span class="price">¥'+b.price+'</span> <button class="chatbuy" onclick="add('+b.i+')">加入</button></div></div>'
}
function startChat(){if($('rank').dataset.paused==='1')return;chatTimer=setInterval(()=>{const l=$('rank');l.insertAdjacentHTML('beforeend',renderChat());chatStep++;while(l.children.length>8)l.removeChild(l.firstElementChild);l.scrollTop=l.scrollHeight},3800)}
function stopChat(){if(chatTimer){clearInterval(chatTimer);chatTimer=null}}
$('rank').innerHTML=picks.slice(0,3).map((b,i)=>'<div class="chat-msg"><span class="av">'+['青','墨','橘'][i]+'</span><div class="body"><div class="who"><b>店员·'+['青禾','墨白','阿橘'][i]+'</b>推荐</div><div class="txt" onclick="detail('+b.i+')">'+safe(chatLines[i])+'　《'+safe(b.title)+'》</div><span class="price">¥'+b.price+'</span> <button class="chatbuy" onclick="add('+b.i+')">加入</button></div></div>').join('')
chatStep=3;startChat()
display([...new Set([...picks,...books])],'精选好书')
let openDetail=null
function detail(i){
 openDetail=i
 const b=books[i]
 const meta='<div class="meta"><h3>'+safe(b.title)+'</h3><p>'+safe(b.author+' 著　·　'+b.press)+'</p><p>'+safe(b.id+(b.parts?' · 整套含：'+b.parts:' · 第'+b.vol+'册')+' · '+safe(b.tags))+'</p><p class="price">¥'+b.price+'</p><p>库存 '+b.stock+' 册'+(b.parts?' · 整套销售':'')+'</p><div class="toc">目录　'+safe(b.toc)+'</div><button onclick="add('+i+')">'+(+b.stock?'加入购物车':'预订此书')+'</button></div>'
 pop('<div class="detail">'+cover(b)+meta+'</div>')
}
const key='leaf.cart.'+(logged?$('welcome').firstChild.textContent:'guest')
let cart=JSON.parse(localStorage.getItem(key)||'{}')
function lines(){return books.filter(b=>Object.hasOwn(cart,b.id)&&cart[b.id]>0)}
function save(){localStorage.setItem(key,JSON.stringify(cart));$('count').textContent=lines().reduce((n,b)=>n+cart[b.id],0)}
if(location.pathname==='/orders'&&location.search==='?ordered'){cart={};history.replaceState(null,'','/orders')}
save()
function add(i){const id=books[i].id;cart[id]=(Number(cart[id])||0)+1;save();showCart()}
function change(i,n){cart[books[i].id]=Math.max(0,Math.floor(n));save();showCart()}
function showCart(){
 const list=lines(),count=list.reduce((n,b)=>n+cart[b.id],0)
 const total=list.reduce((n,b)=>n+b.price*cart[b.id],0)
 const head='<div class="pop-head"><span class="pop-ico">篮</span><div><h2>我的购物车</h2><p>'+(list.length?count+' 件图书 · 定价合计 ¥'+total.toFixed(2):'为你留好席位，挑几本喜欢的书吧')+'</p></div></div>'
 const body=list.length
  ?'<div class="cart-list">'+list.map(b=>`<div class="cart-item"><span class="cart-cover">${cover(b)}</span><div class="cart-info"><strong>${safe(b.title)}</strong><small>${safe(b.author)} · ${safe(b.sub||b.cat)}</small><span class="unit">¥${b.price}</span></div><span class="stepper"><button aria-label="减少" onclick="change(${b.i},${cart[b.id]}-1)">−</button><input aria-label="数量" type="number" min="1" value="${+cart[b.id]}" onchange="change(${b.i},+this.value)"><button aria-label="增加" onclick="change(${b.i},${cart[b.id]}+1)">＋</button></span><span class="cart-sub">¥${(b.price*cart[b.id]).toFixed(2)}</span><button class="cart-del" onclick="change(${b.i},0)">移除</button></div>`).join('')+'</div>'
  :'<div class="cart-empty"><div class="big"><svg width="46" height="46" viewBox="0 0 48 48" fill="none" stroke="#b9a98a" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M9 16h30l-2.5 26h-25L9 16Z"/><path d="M17 18v-5a7 7 0 0 1 14 0v5"/></svg></div><b>购物车还是空的</b><span>去书架上逛逛，把喜欢的书放进来</span></div>'
 const foot=(list.length?'<div class="cart-total"><span class="lbl">定价合计（结算时按等级折扣）</span><span class="amt">¥'+total.toFixed(2)+'</span></div><p class="cart-note">实际应付以结算页为准，缺货图书将作为预订处理。</p>':'')
  +'<div class="pop-actions"><button class="btn-ghost" onclick="modal.close()">'+(list.length?'继续选书':'去逛逛')+'</button>'+(list.length?'<button onclick="checkoutCart()">去结算 →</button>':'')+'</div>'
 pop(head+body+foot)
}
function checkoutCart(){
 if(!logged){login();return}
 location.href='/checkout?cart'
}
if(logged){
 const guest=JSON.parse(localStorage.getItem('leaf.cart.guest')||'{}')
 if(Object.keys(guest).length){cart={...guest,...cart};localStorage.removeItem('leaf.cart.guest');save()}
}
if($('checkout')&&location.search==='?cart'){
 const field=$('checkout').querySelector('input')
 if(!field.form.querySelector('[name=cart]'))field.form.insertAdjacentHTML('beforeend','<input type="hidden" name="cart" value="1">')
 field.oninput=()=>field.form.querySelector('[name=cart]')?.remove()
 field.value=lines().map(b=>b.id+':'+cart[b.id]).join(',')
 field.dispatchEvent(new Event('change'))
 $('checkout').scrollIntoView()
}
if($('checkout')){
 const field=$('checkout').querySelector('input')
 const summary=document.createElement('section')
 summary.style.padding='14px'
 const rate=Number($('checkout').dataset.rate)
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
 window.checkoutReview=review
 review()
}
const params=new URLSearchParams(location.search)
if(params.has('q')){
 $('search').elements[0].value=params.get('q')
 $('search').requestSubmit()
}
if(params.has('cat'))browse(params.get('cat'))
// 内页统一页头（首页不插入）
(function(){
 const meta={'/account':['户','我的账户','个人资料、充值与资金流水','本页数据仅对你可见'],
  '/orders':['单','我的订单','订单明细与物流进度','每次下单立即扣款，分批发货不重复收费'],
  '/checkout':['算','确认订单','核对书目与折后金额','缺货图书将作为预订处理'],
  '/support':['寻','缺书与询价','找不到的书，告诉我们','店员会尽快回复报价与到货情况']}
 const m=meta[location.pathname]
 if(!m||!document.querySelector('main'))return
 const head=document.createElement('div')
 head.className='page-head'
 head.innerHTML='<span class="ph-ico">'+m[0]+'</span><div><h1>'+m[1]+'</h1><p>'+m[2]+'　·　'+m[3]+'</p></div>'
 document.querySelector('main').prepend(head)
})()
// 导航高亮：按当前路径点亮功能区，首页时点亮当前分类
(function(){
 const path=location.pathname
 const topMap={'/account':'/account','/orders':'/orders','/checkout':'/checkout','/support':'/support'}
 document.querySelectorAll('.top a').forEach(a=>{
  if(topMap[path]===new URL(a.href).pathname)a.classList.add('active')
 })
 const navHome=document.querySelector('nav a[href="/"]')
 const cat=params.get('cat')
 if(path==='/'){
  if(navHome)navHome.classList.toggle('active',!cat)
  if(cat)document.querySelectorAll('nav a[data-cat]').forEach(a=>{
   if(a.dataset.cat===cat){a.classList.add('active');if(navHome)navHome.classList.remove('active')}
  })
 }
})()
if(!logged&&location.pathname!=='/')login()

function askPrice(){
 sessionStorage.setItem('leaf.inquiry',$('search').elements[0].value)
 if(logged)location.href='/support'
 else login()
}
if(logged&&sessionStorage.getItem('leaf.inquiry')){
 if(location.pathname==='/support'){
  const field=document.querySelector('button[value="询价"]').form.elements.f0
  field.value=sessionStorage.getItem('leaf.inquiry')
  field.focus()
  sessionStorage.removeItem('leaf.inquiry')
 }else if(location.pathname==='/')location.replace('/support')
}
// 库存实时同步：后台入库/发货改了库存，前端无需刷新即可跟上
let syncing=false
async function syncStock(){
 if(syncing)return
 syncing=true
 try{
  const res=await fetch('/stock',{cache:'no-store'})
  if(!res.ok)return
  const data=await res.json()
  let changed=false
  for(const b of books){
   const n=data[b.id]
   if(n!==undefined&&String(b.stock)!==String(n)){b.stock=String(n);changed=true}
  }
  if(!changed)return
  if(shownList)display(shownList,shownTitle)
  if(modal.open&&openDetail!==null)detail(openDetail)
  if(typeof window.checkoutReview==='function')window.checkoutReview()
 }catch(e){}
 finally{syncing=false}
}
syncStock()
setInterval(syncStock,5000)
document.addEventListener('visibilitychange',()=>{if(!document.hidden)syncStock()})
window.addEventListener('focus',syncStock)
