export const packs = [
  {
    "id": "68219204403414",
    "slug": "cnhl-racing-series-9500mah-22-2v-6s-90c-lipo-battery-with-ec5-plug",
    "base": 26258,
    "sku": "950906EC5 CA"
  },
  {
    "id": "43437901611222",
    "slug": "cnhl-racing-series-8000mah-14-8v-4s-120c-lipo-battery-hardcase-with-ec5-plug",
    "base": 16025,
    "sku": "HC8001204XEC5 CA"
  },
  {
    "id": "42646870130902",
    "slug": "cnhl-racing-series-9500mah-14-8v-4s-90c-lipo-battery-with-ec5-plug",
    "base": 18755,
    "sku": "950904EC5 CA"
  },
  {
    "id": "68216101830870",
    "slug": "cnhl-g-plus-5000mah-22-2v-6s-70c-lipo-battery-soft-pack-without-connector",
    "base": 12378,
    "sku": "500706NC CA"
  }
];
const root='https://chinahobbyline.com/';
async function shop(path,options={}) {
 const r=await fetch(root+path+'?country=CA',{...options,headers:{'User-Agent':'Voltwatch/1.0',Accept:'*/*',...options.headers},signal:AbortSignal.timeout(12000)});
 if(!r.ok) throw Error('HTTP '+r.status);
 return r;
}
async function rate(){
 const r=await shop('products/'+packs[0].slug);
 const reader=r.body.getReader();
 let text='';
 try{
 while(text.length<180000){
 const {done,value}=await reader.read();if(done)break;
 text+=new TextDecoder().decode(value);
 const m=text.match(/Shopify.currency\s*=\s*(\{[^}]+\})/);
 if(m){const j=JSON.parse(m[1]);if(j.active==='CAD'&&+j.rate>0)return +j.rate;break}
 }
 }finally{reader.cancel().catch(()=>{})}
 throw Error('Currency unverified');
}
async function cart(p,n){
 const r=await shop('cart/add.js',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:Number(p.id),quantity:n})});
 const line=await r.json();
 const cookie=r.headers.getAll('Set-Cookie').map(s=>s.split(';')[0]).join('; ');
 const j=await (await shop('cart.js',{headers:{Cookie:cookie}})).json();
 const v=j.items[0];
 if(j.currency!=='CAD'||j.items.length!==1||j.item_count!==n||String(v.variant_id)!==p.id||v.variant_title!=='CA'||v.sku!==p.sku||!(j.total_price>0))throw Error('Cart mismatch');
 return {n,total:j.total_price,original:v.original_price,discount:j.total_discount,labels:j.cart_level_discount_applications.map(a=>a.title),line:line.final_line_price};
}
export function evaluate(p,product,fx,history,carts,now){
 const v=product.variants.find(x=>String(x.id)===p.id&&x.title==='CA'&&x.sku===p.sku);
 if(product.handle!==p.slug||!v||!Number.isSafeInteger(v.price)||v.price<=0)throw Error('CA mismatch');
 const day=Math.floor(now/86400000);
 const past=history.filter(h=>h.d<day&&h.d>=day-365);
 const samples=past.filter(h=>h.d>=day-90).map(h=>h.price/h.fx).sort((a,b)=>a-b);
 const k=Math.floor(samples.length/2);
 const median=samples.length?Math.round((samples[k]+samples[samples.length-1-k])*fx/2):null;
 const base=Math.round(p.base*fx/1.4711052);
 const offers=[{n:1,total:v.price}];
 for(const b of v.quantity_price_breaks||[])if(b.minimum_quantity>1&&b.price>0)offers.push({n:b.minimum_quantity,total:b.price*b.minimum_quantity});
 for(const x of product.variants){
 const m=x.title.match(/^CA\s*\/\s*(\d+)\s*Packs?$/i);
 if(m&&+m[1]>1&&x.available&&x.price>0)offers.push({n:+m[1],total:x.price,variant:String(x.id)});
 }
 for(const c of carts)if(c.original===v.price&&c.total>0&&c.discount>0&&c.total+c.discount===c.n*v.price)offers.push({n:c.n,total:c.total});
 const single=Math.min(...offers.filter(o=>o.n===1).map(o=>o.total));
 const ref=v.compare_at_price>v.price?v.compare_at_price:Math.max(v.price,base>v.price+2?base:v.price,median>v.price+2?median:v.price);
 const deals=offers.filter(o=>o.n===1?o.total<ref:o.total<single*o.n).map(o=>({...o,pct:100*(1-o.total/(ref*o.n))})).sort((a,b)=>b.pct-a.pct||a.n-b.n);
 const best=v.available?deals[0]:null;
 const points=v.available?[...past,{d:day,price:single,fx}]:past;
 return {id:p.id,at:now,price:single,ref,stock:v.available,median,points,best:best||null,checks:carts.length,offers:v.available?deals.filter((o,i)=>deals.findIndex(x=>x.n===o.n)===i):[]};
}
async function scan(env){
 const old=await env.HISTORY.get('feed','json')||{rows:[]};
 const fx=await rate();
 const rows=await Promise.all(packs.map(async p=>{
 const last=old.rows.find(r=>r.id===p.id);
 try{
 const product=await (await shop('products/'+p.slug+'.js')).json();
 const now=Date.now(),history=last?.points||[];
 const first=evaluate(p,product,fx,history,[],now);
 const carts=[];
 if(first.stock)for(const n of [1,2,3,4]){
 try{carts.push(await cart(p,n))}catch(e){console.log(p.id,n,e.message)}
 }
 return evaluate(p,product,fx,history,carts,now);
 }catch(e){return {...last,id:p.id,error:e.message}}
 }));
 const feed={currency:'CAD',rows};
 await env.HISTORY.put('feed',JSON.stringify(feed));
 return feed;
}
export default {
 async scheduled(event,env){const feed=await env.HISTORY.get("feed","json");if(!feed?.rows.every(r=>!r.error&&Date.now()-r.at<20*3600000&&(!r.stock||r.checks===4)))await scan(env)},
 async fetch(req,env){

 if(new URL(req.url).pathname!='/v1'||req.method!=='GET')return new Response('Not found',{status:404});
 const data=await env.HISTORY.get('feed');
 return new Response(data||'{}',{status:data?200:503,headers:{'content-type':'application/json','cache-control':'max-age=120'}});
 }
}
