// Hent Mat: narrow, authenticated TomTom relay. No customer data logging.
const issuer = "https://securetoken.google.com/hent-mat";
const jwksUrl = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const firebaseClientKey = "AIzaSyBjNZuZ4kRQYympToAEq04kc56QqFkDNi4"; // Same public Firebase client identifier as the Android app.
const limits = { route:{daily:500,monthly:10000,user:160}, search:{daily:300,monthly:6000,user:120} };
const json = (body,status=200) => Response.json(body,{status,headers:{"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}});
const err = (status,code) => json({error:code},status);
const bytes = s => Uint8Array.from(atob(s.replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
const decode = s => JSON.parse(new TextDecoder().decode(bytes(s)));
let keys = { until:0, checked:0, values:[] };
// Keep only completed public-key data across requests. Worker I/O and promises
// must belong to the request that created them.
async function boundedFetch(url, options, timeout, fetcher){
  const controller=new AbortController();
  const timer=setTimeout(()=>controller.abort(),timeout);
  try{
    // Workers rejects redirect:"error" on these upstream requests.
    // "manual" prevents following redirects, and any 3xx is rejected explicitly.
    const init={...options,redirect:"manual",signal:controller.signal};
    const response=await (fetcher?fetcher(String(url),init):fetch(String(url),init));
    if(response.redirected||(response.status>=300&&response.status<400))throw Error("upstream_redirect");
    return response;
  }
  finally{clearTimeout(timer);}
}
async function getKey(kid) {
  const now=Date.now();
  if (now>=keys.until || (!keys.values.some(k=>k.kid===kid) && now>=keys.checked+60000)) {
    let response;
    try{response=await boundedFetch(jwksUrl,{redirect:"manual"},5200);}catch(e){throw Error("keys_"+transportFailure(e));}
    if(!response.ok)throw Error("keys_http");
    const data=await response.json();
    if(!Array.isArray(data.keys)||data.keys.length>30)throw Error("keys_format");
    const maxAge=Number(/max-age=(\d+)/i.exec(response.headers.get("cache-control")||"")?.[1]||300);
    keys={values:data.keys,checked:Date.now(),until:Date.now()+Math.min(maxAge,3600)*1000};
  }
  return keys.values.find(k=>k.kid===kid&&k.kty==="RSA");
}
// A project-scoped identity must be presented even before contacting Firebase.
// This is only a prefilter, never a proof of authentication.
function transportFailure(e){
  const message=String(e?.message||"").toLowerCase();
  if(e?.name==="AbortError"||message.includes("timeout")||message.includes("timed out"))return "timeout";
  if(message.includes("illegal invocation")||message.includes("incorrect this"))return "invocation";
  if(message.includes("dns")||message.includes("resolve"))return "dns";
  if(message.includes("certificate")||message.includes("tls"))return "tls";
  if(message==="upstream_redirect")return "redirect";
  return "network";
}
function candidate(token) {
  if(typeof token!=="string"||token.length>8192)throw Error("token");
  const parts=token.split(".");
  if(parts.length!==3||parts.some(p=>!p||!/^[A-Za-z0-9_-]+$/.test(p)))throw Error("token");
  const [head,payload,sig]=parts;
  const h=decode(head),p=decode(payload);
  if(h.alg!=="RS256"||typeof h.kid!=="string"||!h.kid||h.kid.length>128||
     p.iss!==issuer||p.aud!=="hent-mat"||typeof p.sub!=="string"||!p.sub||p.sub.length>128)
    throw Error("claims");
  return {head,payload,sig,h,p};
}
function allowedUid(allowed,uid){
  // All accounts still require a valid Firebase token and verified email.
  return allowed==="ALL_VERIFIED"||allowed.split(",").map(x=>x.trim()).filter(Boolean).includes(uid);
}
export async function verifyToken(token,allowed,resolveKey=getKey,now=Date.now()/1000){
  const {head,payload,sig,h,p}=candidate(token);
  if(!allowedUid(allowed,p.sub))throw Error("not allowed");
  if(!Number.isInteger(p.exp)||p.exp<=now||!Number.isInteger(p.iat)||p.iat>now+5||
     !Number.isInteger(p.auth_time)||p.auth_time>now+5||p.exp-p.iat>3700||
     p.email_verified!==true)throw Error("claims");
  const jwk=await resolveKey(h.kid);
  if(!jwk)throw Error("key");
  const key=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
  if(!await crypto.subtle.verify("RSASSA-PKCS1-v1_5",key,bytes(sig),new TextEncoder().encode(head+"."+payload)))throw Error("signature");
  return p.sub;
}
// The Firebase Identity Toolkit accounts:lookup endpoint validates the Firebase
// ID token and returns the account associated with that authenticated token.
// Never accept decoded claims alone. The fallback handles key rotation,
// platform signature issues, or stale verified-email claims.
// No token, user details, coordinates or raw errors are logged.
let fallbackWindow=0,fallbackAttempts=0;
export async function firebaseLookup(token,uid,fetcher){
  const url=new URL("https://identitytoolkit.googleapis.com/v1/accounts:lookup");
  url.searchParams.set("key",firebaseClientKey);
  let response;
  try{
    response=await boundedFetch(url,{method:"POST",redirect:"manual",
      headers:{"Content-Type":"application/json","Accept":"application/json"},body:JSON.stringify({idToken:token})},5100,fetcher);
  }catch(e){throw Error("auth_unavailable", {cause:"lookup_"+transportFailure(e)});}
  if(response.status===429||response.status>=500)throw Error("auth_unavailable",{cause:"lookup_http_"+response.status});
  if(!response.ok)throw Error("token");
  let data;
  try{data=await response.json();}catch{throw Error("auth_unavailable",{cause:"lookup_format"});}
  if(!Array.isArray(data.users)||data.users.length!==1||
     data.users[0].localId!==uid||data.users[0].emailVerified!==true||data.users[0].disabled===true)throw Error("token");
  return uid;
}
export async function authenticate(token,allowed,local=verifyToken,online=firebaseLookup){
  const {p}=candidate(token);
  if(!allowedUid(allowed,p.sub))throw Error("not allowed");
  try{const validated=await local(token,allowed);if(validated!==p.sub)throw Error("token");return validated;}catch(localError){
    // Bounded fallback load per isolate. This does not bypass the existing global route quotas.
    const window=Math.floor(Date.now()/60000);
    if(window!==fallbackWindow){fallbackWindow=window;fallbackAttempts=0;}
    if(++fallbackAttempts>20)throw Error("auth_unavailable",{cause:"lookup_throttled"});
    let validated;
    try{validated=await online(token,p.sub);}catch(e){
      if(e.message==="auth_unavailable")e.localStage=["keys_http","keys_format","keys_network","keys_timeout","keys_invocation","keys_dns","keys_tls","keys_redirect","key","signature","claims"].includes(localError.message)?localError.message:"local_validation";
      throw e;
    }
    if(validated!==p.sub)throw Error("token");
    return validated;
  }
}
function point(p) {
  // The first release is intentionally France metropolitan only.
  if(!Array.isArray(p)||p.length!==2||!p.every(Number.isFinite)||p[0]<41||p[0]>52||p[1]<-6||p[1]>10)throw Error("coordinate");
  return p.map(v=>v.toFixed(6)).join(",");
}
export function upstream(kind,body,key) {
  if(!body||typeof body!=="object"||Array.isArray(body))throw Error("body");
  let u;
  if(kind==="route"){
    if(!Array.isArray(body.points)||body.points.length!==2)throw Error("points");
    u=new URL("https://api.tomtom.com/routing/1/calculateRoute/"+body.points.map(point).join(":")+"/json");
    for(const [k,v] of Object.entries({routeType:"fastest",traffic:"true",travelMode:"car",computeTravelTimeFor:"all",instructionsType:"text",language:"fr-FR",maxAlternatives:"1"}))u.searchParams.set(k,v);
    u.searchParams.append("sectionType","traffic");u.searchParams.append("sectionType","speedLimit");
  }else if(kind==="search"){
    if(typeof body.query!=="string"||body.query.trim().length<3||body.query.length>140||/[\u0000-\u001F]/.test(body.query))throw Error("query");
    u=new URL("https://api.tomtom.com/search/2/search/"+encodeURIComponent(body.query.trim())+".json");
    for(const [k,v] of Object.entries({countrySet:"FR",limit:"12",typeahead:"true",language:"fr-FR",idxSet:"POI"}))u.searchParams.set(k,v);
    if(body.center!=null){const p=point(body.center).split(",");u.searchParams.set("lat",p[0]);u.searchParams.set("lon",p[1]);}
  }else throw Error("kind");
  u.searchParams.set("key",key);
  return u;
}
async function smallBody(request){
  if(!request.body||Number(request.headers.get("content-length")||0)>4096)throw Error("size");
  const reader=request.body.getReader(), chunks=[];let size=0;
  try{while(true){const {value,done}=await reader.read();if(done)break;size+=value.length;if(size>4096)throw Error("size");chunks.push(value);}}
  finally{await reader.cancel().catch(()=>{});}
  const data=new Uint8Array(size);let offset=0;for(const c of chunks){data.set(c,offset);offset+=c.length;}
  return JSON.parse(new TextDecoder().decode(data));
}
// Keep only aggregate monthly/daily counts after the UTC day changes.
export function rollQuota(state,day) {
  const month=day.slice(0,7);
  if(!state||state.month!==month)return {month,counts:{},day,dayCounts:{},users:{}};
  if(state.day!==day)return {...state,day,dayCounts:{},users:{}};
  return state;
}
export function nextQuota(state,day,kind,uid) {
  if(!Object.hasOwn(limits,kind))throw Error("kind");
  const limit=limits[kind];
  state=rollQuota(state,day);
  const monthly=state.counts[kind]||0,daily=state.dayCounts[kind]||0;
  // Prefix UID to prevent prototype-property collisions.
  const k="u:"+uid;const user=state.users[k]?.[kind]||0;
  if(monthly>=limit.monthly||daily>=limit.daily||user>=limit.user)return null;
  return {...state,counts:{...state.counts,[kind]:monthly+1},dayCounts:{...state.dayCounts,[kind]:daily+1},
    users:{...state.users,[k]:{...state.users[k],[kind]:user+1}}};
}
const utcDay=now=>new Date(now).toISOString().slice(0,10);
const nextMidnight=day=>Date.parse(day+"T00:00:00Z")+86400000;
async function scheduleQuotaCleanup(txn,state){
  if(Object.keys(state.users).length===0)return;
  const due=nextMidnight(state.day);
  if(await txn.getAlarm()!==due)await txn.setAlarm(due);
}
// One globally coordinated counter for this project, atomic even with concurrent devices.
// Alarms clear prior-day identifiers even when no further request is received.
export class Quota {
  constructor(ctx){this.ctx=ctx;}
  async fetch(request){
    const {kind,uid}=await request.json();
    if(!Object.hasOwn(limits,kind)||typeof uid!=="string"||!uid||uid.length>128)return new Response(null,{status:400});
    const ok=await this.ctx.storage.transaction(async txn=>{
      const day=utcDay(Date.now());
      const previous=await txn.get("budget"),rolled=rollQuota(previous,day);
      const state=nextQuota(rolled,day,kind,uid);
      // Persist rollover even if the remaining monthly aggregate quota is exhausted.
      if(state||rolled!==previous)await txn.put("budget",state||rolled);
      await scheduleQuotaCleanup(txn,state||rolled);
      return state!==null;
    });
    return new Response(null,{status:ok?204:429});
  }
  async alarm(){
    await this.ctx.storage.transaction(async txn=>{
      const previous=await txn.get("budget");
      if(!previous)return;
      const rolled=rollQuota(previous,utcDay(Date.now()));
      if(rolled!==previous)await txn.put("budget",rolled);
      // A late or retried alarm must not remove today's active per-user counters.
      await scheduleQuotaCleanup(txn,rolled);
    });
  }
}
export default {async fetch(request,env){
  const u=new URL(request.url);
  if(request.method==="GET"&&u.pathname==="/health")return json({ready:Boolean(env.TOMTOM_API_KEY&&env.ALLOWED_UIDS&&env.QUOTA),version:5});
  if(request.method!=="POST"||!["/v1/route","/v1/search"].includes(u.pathname)||u.search)return err(404,"not_found");
  if(!env.TOMTOM_API_KEY||!env.ALLOWED_UIDS||!env.QUOTA)return err(503,"not_configured");
  let uid;
  try{uid=await authenticate((request.headers.get("authorization")||"").replace(/^Bearer /,""),env.ALLOWED_UIDS);}catch(e){if(e.message==="auth_unavailable")return json({error:"auth_unavailable",stage:typeof e.cause==="string"&&/^lookup_(timeout|network|invocation|dns|tls|redirect|format|throttled|http_[45][0-9]{2})$/.test(e.cause)?e.cause:"lookup",localStage:e.localStage||"unknown"},503);return err(e.message==="not allowed"?403:401,"not_authorized");}
  const kind=u.pathname.split("/").pop();
  let url;
  try{url=upstream(kind,await smallBody(request),env.TOMTOM_API_KEY);}catch{return err(400,"invalid_request");}
  try{
    const budget=await env.QUOTA.get(env.QUOTA.idFromName("hent-mat-v1")).fetch("https://quota.internal/reserve",{method:"POST",body:JSON.stringify({kind,uid})});
    if(budget.status===429)return err(429,"budget_limit");
    if(budget.status!==204)return err(503,"budget_unavailable");
    const result=await boundedFetch(url,{redirect:"manual",headers:{Accept:"application/json"}},6500);
    if(!result.ok)return err(result.status===429?429:502,"provider_unavailable");
    const body=await result.text();
    if(body.length>3000000)return err(502,"provider_response");
    return new Response(body,{status:200,headers:{"Content-Type":"application/json","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}});
  }catch{return err(503,"provider_unavailable");}
}};
