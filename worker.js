// sepay Worker：網頁版 + 原生 App API。儲存 STORAGE=kv 用 KV LEDGER，d1 用 D1 DB。
// 變數 USER/USERPASS/TITLE/SECRET/ADMINPASSWORD/STORAGE，密碼密鑰用 Secret 類型。
function json(d,s=200){return Response.json(d,{status:s});}
function pj(t,f){try{return JSON.parse(t);}catch{return f;}}
function cleanCard(o){if(!o||typeof o!=="object")return null;const a=String(o.a||"").trim();if(!a)return null;
 return{v:1,a,b:Number.isFinite(o.b)?Math.max(0,Math.floor(o.b)):0,n:Number.isFinite(o.n)?Math.max(0,Math.floor(o.n)):0};}
function evaluate(card,known){
 if(!known)return{status:"suspicious",message:"未知帳號，疑似偽造卡，必須強制操作。"};
 if(card.n<known.n||card.b<known.b)return{status:"suspicious",message:"疑似複製／回放卡，必須強制操作。"};
 if(card.n===known.n&&card.b===known.b)return{status:"ok",message:"與伺服器記錄一致，為正常卡。"};
 return{status:"newer",message:"卡片較新。"};}
function rid(p){const b=crypto.getRandomValues(new Uint8Array(4));return p+"-"+[...b].map(x=>x.toString(16).padStart(2,"0")).join("");}
export default{async fetch(req,env){
 const u=new URL(req.url),title=env.TITLE||"sepay",mode=(env.STORAGE||"kv").toLowerCase(),useKV=mode!=="d1"&&env.LEDGER;
 const store={
  async get(k){if(useKV)return await env.LEDGER.get(k);
   await env.DB.prepare("CREATE TABLE IF NOT EXISTS ledger(k TEXT PRIMARY KEY,v TEXT)").run();
   const r=await env.DB.prepare("SELECT v FROM ledger WHERE k=?").bind(k).first();return r?r.v:null;},
  async put(k,v){if(useKV){await env.LEDGER.put(k,v);return;}
   await env.DB.prepare("CREATE TABLE IF NOT EXISTS ledger(k TEXT PRIMARY KEY,v TEXT)").run();
   await env.DB.prepare("INSERT INTO ledger(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v").bind(k,v).run();}};
 const loadLedger=async()=>pj((await store.get("ledger"))||"{}",{});
 const saveLedger=async(l)=>store.put("ledger",JSON.stringify(l));
 const loadPending=async()=>pj((await store.get("pending"))||"{}",{});
 const savePending=async(p)=>store.put("pending",JSON.stringify(p));
 function checkLogin(b){const users=pj(env.USER||"[]",[]),passes=pj(env.USERPASS||"{}",{});
  return Array.isArray(users)&&users.includes(b.user)&&passes[b.user]!==undefined&&String(passes[b.user])===String(b.password);}
 function checkAdmin(b){return !!env.ADMINPASSWORD&&String(b.adminPassword||"")===String(env.ADMINPASSWORD);}

 if(u.pathname==="/api/config")return json({storage:mode,title});
 if(u.pathname==="/api/login"){const b=await req.json().catch(()=>({}));return json({ok:checkLogin(b)});}
 if(u.pathname==="/api/verify-password"){const b=await req.json().catch(()=>({}));
  return json({ok:!!env.ADMINPASSWORD&&String(b.password||"")===String(env.ADMINPASSWORD)});}
 if(u.pathname==="/api/restore"){const b=await req.json().catch(()=>({}));
  if(!env.ADMINPASSWORD||String(b.password||"")!==String(env.ADMINPASSWORD))return new Response("unauthorized",{status:401});
  await saveLedger(b.data||{});return json({ok:true});}
 if(u.pathname==="/api/ledger"){
  if(req.method==="POST"){if(env.SECRET&&req.headers.get("x-secret")!==env.SECRET)return new Response("unauthorized",{status:401});
   await store.put("ledger",await req.text());return json({ok:true});}
  return new Response((await store.get("ledger"))||"{}",{headers:{"content-type":"application/json"}});}

 // 原生 App API：App 唔開網頁，全部經 API，資料存伺服器。
 // 開卡／扣款／充值兩步：伺服器先生成要寫入卡嘅內容，App 拍卡寫入成功後 commit 先更新賬本。
 if(u.pathname==="/api/app/login"){const b=await req.json().catch(()=>({}));
  if(!checkLogin(b))return json({ok:false,error:"用戶或密碼唔啱"},401);
  return json({ok:true,title,storage:mode});}
 if(u.pathname==="/api/app/card/open"){const b=await req.json().catch(()=>({}));
  if(!checkLogin(b))return json({ok:false,error:"未登入"},401);
  const balance=Number.isFinite(b.balance)?Math.max(0,Math.floor(b.balance)):0;
  const ledger=await loadLedger();let account=String(b.account||"").trim();
  if(!account){do{account=rid("a");}while(ledger[account]);}
  else if(ledger[account])return json({ok:false,error:"帳號已存在，不能重複開卡"},409);
  const card={v:1,a:account,b:balance,n:0},txId=rid("tx"),pending=await loadPending();
  pending[txId]={type:"open",card,t:Date.now()};await savePending(pending);
  return json({ok:true,txId,card,cardText:JSON.stringify(card)});}
 if(u.pathname==="/api/app/card/read"){const b=await req.json().catch(()=>({}));
  if(!checkLogin(b))return json({ok:false,error:"未登入"},401);
  const card=cleanCard(b.card);if(!card)return json({ok:false,error:"不是本系統卡片格式"},400);
  const ledger=await loadLedger(),known=ledger[card.a]||null,r=evaluate(card,known);
  return json({ok:true,card,known,status:r.status,message:r.message});}
 if(u.pathname==="/api/app/card/transaction"){const b=await req.json().catch(()=>({}));
  if(!checkLogin(b))return json({ok:false,error:"未登入"},401);
  const card=cleanCard(b.card);if(!card)return json({ok:false,error:"不是本系統卡片格式"},400);
  const amount=Number.isFinite(b.amount)?Math.floor(b.amount):0;
  if(amount<1)return json({ok:false,error:"金額必須大於 0"},400);
  if(b.type!=="spend"&&b.type!=="recharge")return json({ok:false,error:"type 必須是 spend 或 recharge"},400);
  const ledger=await loadLedger(),known=ledger[card.a]||null,r=evaluate(card,known);
  if(r.status==="suspicious"&&!b.force)return json({ok:false,needForce:true,status:r.status,message:r.message},409);
  if(b.force&&!checkAdmin(b))return json({ok:false,error:"管理員密碼唔啱"},401);
  const newCard={...card};
  if(b.type==="spend"){if(card.b<amount)return json({ok:false,error:"餘額不足，無法扣款"},400);newCard.b-=amount;}
  else newCard.b+=amount;
  newCard.n+=1;
  const txId=rid("tx"),pending=await loadPending();
  pending[txId]={type:b.type,card:newCard,amount,note:String(b.note||""),t:Date.now()};await savePending(pending);
  return json({ok:true,txId,card:newCard,cardText:JSON.stringify(newCard),status:r.status,message:r.message});}
 if(u.pathname==="/api/app/card/commit"){const b=await req.json().catch(()=>({}));
  if(!checkLogin(b))return json({ok:false,error:"未登入"},401);
  const pending=await loadPending(),tx=pending[String(b.txId||"")];
  if(!tx)return json({ok:false,error:"交易不存在或已完成"},404);
  const ledger=await loadLedger();
  ledger[tx.card.a]={b:tx.card.b,n:tx.card.n,t:Date.now()};await saveLedger(ledger);
  delete pending[String(b.txId)];await savePending(pending);
  return json({ok:true,card:tx.card});}
 if(u.pathname==="/api/app/card/search"){const b=await req.json().catch(()=>({}));
  const account=String(b.account||"").trim();
  if(!account)return json({ok:false,error:"請輸入卡號"},400);
  const ledger=await loadLedger(),known=ledger[account]||null;
  if(!known)return json({ok:false,error:"找不到此卡號"},404);
  return json({ok:true,account,balance:known.b,n:known.n});}

 const code=u.pathname.startsWith("/admin")?"7NQNTU8N":u.pathname.startsWith("/calc")?"YVA9MP38":u.pathname.startsWith("/user")?"HTQBTKFD":"FEQFRMHA";
 const r=await fetch("https://share.leleai.bond/f/"+code);
 const html=(await r.text()).split("X ").join(title+" ");
 return new Response(html,{headers:{"content-type":"text/html;charset=utf-8"}});
}};
