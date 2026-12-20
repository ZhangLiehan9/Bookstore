const fs=require('fs')
;(async()=>{
const pages=await (await fetch('http://127.0.0.1:19815/json')).json()
const ws=new WebSocket(pages.find(p=>p.type==='page').webSocketDebuggerUrl)
await new Promise(r=>ws.onopen=r)
let id=0
function call(method,params={}){return new Promise(r=>{ws.onmessage=e=>{let m=JSON.parse(e.data);if(m.id===id)r(m.result)};ws.send(JSON.stringify({method,id:++id,params}))})}
async function evaluate(expression){let res=await call('Runtime.evaluate',{expression,returnByValue:true});if(res.exceptionDetails)throw Error(res.exceptionDetails.exception.description);console.log(res.result.value)}
await call('Emulation.setDeviceMetricsOverride',{width:1380,height:940,deviceScaleFactor:1,mobile:false})
await call('Page.navigate',{url:'http://127.0.0.1:19813/'})
await new Promise(r=>setTimeout(r,1800))
fs.writeFileSync('preview.png',Buffer.from((await call('Page.captureScreenshot')).data,'base64'))
await evaluate(`[...document.querySelectorAll('.cats div')].map(row=>{row.firstChild.click();return document.querySelector('#listTitle').textContent})`)
await evaluate(`$('search').elements[0].value='边城';$('search').requestSubmit();$('grid').querySelector('footer button').click();[grid.innerText,$('panel').innerText]`)
await call('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true})
await evaluate('document.body.scrollWidth')
await evaluate(`login(1);Array.from(panel.querySelectorAll('input')).forEach((f,i)=>f.value=['reader'+Date.now(),'test','小青','杭州'][i]);panel.querySelector('form button').click()`)
await new Promise(r=>setTimeout(r,2100))
await evaluate(`if(main.innerText.trim())throw Error('unexpected home content');checkoutCart()`)
for(const path of ['checkout','account','orders','support']){
 if(path!=='checkout')await call('Page.navigate',{url:'http://127.0.0.1:19813/'+path})
 await new Promise(r=>setTimeout(r,1000))
 await evaluate(`[location.pathname, ...Array.from(main.querySelectorAll('h2'),h=>h.innerText),$('checkout')?.innerText]`)
}
ws.close()
})().catch(e=>{console.error(e);process.exit(1)})
