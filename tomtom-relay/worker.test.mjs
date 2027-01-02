import {test} from "node:test";
import assert from "node:assert/strict";
import worker,{verifyToken,upstream,nextQuota,rollQuota,Quota,authenticate,firebaseLookup} from "./worker.mjs";
const enc=x=>Buffer.from(JSON.stringify(x)).toString("base64url");
const pair=await crypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
const jwk=await crypto.subtle.exportKey("jwk",pair.publicKey);
const now=Math.floor(Date.now()/1000), claims={aud:"hent-mat",iss:"https://securetoken.google.com/hent-mat",sub:"allowed",email_verified:true,iat:now-5,exp:now+3550,auth_time:now-100};
async function token(p=claims,h={alg:"RS256",kid:"test"}){const t=enc(h)+"."+enc(p);const sig=await crypto.subtle.sign("RSASSA-PKCS1-v1_5",pair.privateKey,new TextEncoder().encode(t));return t+"."+Buffer.from(sig).toString("base64url");}
test("valid signature + exact Firebase issuer, audience and allowlist",async()=>{assert.equal(await verifyToken(await token(),"allowed",()=>jwk,now),"allowed");});
test("reject unverified, wrong project, expired, wrong signature/uid/algorithm",async()=>{
  for(const p of [{...claims,email_verified:false},{...claims,aud:"evil"},{...claims,iss:"https://evil"},{...claims,exp:now-1},{...claims,sub:"not-allowed"}]){
    await assert.rejects(verifyToken(await token(p),"allowed",()=>jwk,now));
  }
  await assert.rejects(verifyToken(await token(claims,{alg:"none",kid:"test"}),"allowed",()=>jwk,now));
  const t=await token();const parts=t.split(".");parts[1]=enc({...claims,auth_time:now-90});
  await assert.rejects(verifyToken(parts.join("."),"allowed",()=>jwk,now));
});
test("route confined to TomTom route with explicit traffic and no injected parameters",()=>{
  const u=upstream("route",{points:[[48.57,-3.85],[48.60,-3.82]],routeType:"shortest",key:"evil"},"private");
  assert.equal(u.hostname,"api.tomtom.com");assert.equal(u.searchParams.get("key"),"private");assert.equal(u.searchParams.get("traffic"),"true");assert.deepEqual(u.searchParams.getAll("sectionType"),["traffic","speedLimit"]);
  assert.throws(()=>upstream("route",{points:[[0,0],[1,1]]},"private"));
  assert.throws(()=>upstream("route",{points:[[48.57,-3.85],[48.60,-3.82],[48.61,-3.81]]},"private"));
});
test("search stays in France, encodes query, validates center",()=>{
  const u=upstream("search",{query:"tabac & key=evil",center:[48.57,-3.85]},"private");
  assert.equal(u.searchParams.get("countrySet"),"FR");assert.equal(u.searchParams.get("key"),"private");assert.equal(u.searchParams.get("idxSet"),"POI");assert.match(u.pathname,/%26/);
  assert.throws(()=>upstream("search",{query:"a"},"private"));
});
test("per-user, daily and monthly counters, independent route/search",()=>{
  let s;for(let i=0;i<160;i++)s=nextQuota(s,"2027-01-01","route","one");
  assert.equal(nextQuota(s,"2027-01-01","route","one"),null);
  assert.ok(nextQuota(s,"2027-01-01","search","one"));
  for(let i=0;i<340;i++)s=nextQuota(s,"2027-01-01","route","user-"+i);
  assert.equal(nextQuota(s,"2027-01-01","route","another"),null);
  s=nextQuota(s,"2027-01-02","route","one");assert.equal(s.counts.route,501);assert.equal(s.dayCounts.route,1);
  s.counts.route=10000;assert.equal(nextQuota(s,"2027-01-02","route","one"),null);
  assert.equal(nextQuota(s,"2027-02-01","route","one").counts.route,1);
});
test("unconfigured relay fails closed; arbitrary path inaccessible",async()=>{
  assert.equal((await worker.fetch(new Request("https://example.com/v1/route",{method:"POST"}),{})).status,503);
  assert.equal((await worker.fetch(new Request("https://example.com/proxy",{method:"POST"}),{})).status,404);
  assert.equal((await worker.fetch(new Request("https://example.com/health"),{})).status,200);
});

test("all-verified mode still requires a genuine signed verified Firebase session",async()=>{
  assert.equal(await verifyToken(await token({...claims,sub:"another"}),"ALL_VERIFIED",()=>jwk,now),"another");
  await assert.rejects(verifyToken(await token({...claims,sub:"another",email_verified:false}),"ALL_VERIFIED",()=>jwk,now));
  await assert.rejects(verifyToken(await token({...claims,aud:"another-project"}),"ALL_VERIFIED",()=>jwk,now));
  const parts=(await token()).split(".");parts[2]="AAAA";
  await assert.rejects(verifyToken(parts.join("."),"ALL_VERIFIED",()=>jwk,now));
});
test("online Firebase fallback only accepts the authorised identity returned by Firebase",async()=>{
  const t=await token();
  const failed=async()=>{throw Error("key");};
  const verified=async(input,uid)=>{assert.equal(input,t);assert.equal(uid,"allowed");return uid;};
  assert.equal(await authenticate(t,"allowed",failed,verified),"allowed");
  await assert.rejects(authenticate(t,"someone-else",failed,verified));
  await assert.rejects(authenticate(await token({...claims,aud:"evil"}),"ALL_VERIFIED",failed,verified));
  await assert.rejects(authenticate(t,"ALL_VERIFIED",failed,async()=>"wrong-user"));
  await assert.rejects(authenticate(t,"ALL_VERIFIED",failed,async()=>{throw Error("token");}));
});
test("Firebase lookup validates HTTPS destination, exact UID, verified email and successful response",async()=>{
  const t=await token();
  const response=(user,status=200)=>async(url,params)=>{
    assert.equal(new URL(url).origin,"https://identitytoolkit.googleapis.com");
    assert.equal(new URL(url).pathname,"/v1/accounts:lookup");assert.equal(params.redirect,"manual");
    assert.equal(params.method,"POST");assert.equal(JSON.parse(params.body).idToken,t);
    return Response.json({users:[user]},{status});
  };
  assert.equal(await firebaseLookup(t,"allowed",response({localId:"allowed",emailVerified:true})),"allowed");
  for(const user of [{localId:"other",emailVerified:true},{localId:"allowed",emailVerified:false},{localId:"allowed",emailVerified:true,disabled:true}]){
    await assert.rejects(firebaseLookup(t,"allowed",response(user)));
  }
  await assert.rejects(firebaseLookup(t,"allowed",response({},400)));
  await assert.rejects(firebaseLookup(t,"allowed",response({},503)),/auth_unavailable/);
});

test("Firebase transport failures are classified without exposing raw errors",async()=>{
 const t=await token();
 await assert.rejects(firebaseLookup(t,"allowed",async()=>{throw new Error("private diagnostic");}),e=>e.message==="auth_unavailable"&&e.cause==="lookup_network");
 await assert.rejects(firebaseLookup(t,"allowed",async()=>Response.json({},{status:503})),e=>e.message==="auth_unavailable"&&e.cause==="lookup_http_503");
});

test("a redirect is never followed or treated as an authenticated response",async()=>{
 const t=await token();
 await assert.rejects(firebaseLookup(t,"allowed",async(url,params)=>{assert.equal(params.redirect,"manual");return Response.redirect("https://example.com",302);}),e=>e.message==="auth_unavailable"&&e.cause==="lookup_redirect");
});

test("UTC rollover erases identifiers without resetting current month totals",()=>{
  const state=nextQuota(undefined,"2027-01-01","route","disposable-user");
  const rolled=rollQuota(state,"2027-01-02");
  assert.deepEqual(rolled.users,{});
  assert.deepEqual(rolled.dayCounts,{});
  assert.equal(rolled.counts.route,1);
  assert.equal(rollQuota(rolled,"2027-01-02"),rolled);
  assert.deepEqual(rollQuota(rolled,"2027-02-01").counts,{});
});
test("quota alarm removes old identifiers on idle days and preserves current-day limits",async()=>{
  const today=new Date().toISOString().slice(0,10);
  const yesterday=new Date(Date.now()-86400000).toISOString().slice(0,10);
  let budget=nextQuota(undefined,yesterday,"route","old-identity"),alarmAt=null;
  const txn={get:async()=>budget,put:async(k,v)=>{assert.equal(k,"budget");budget=v;},
    getAlarm:async()=>alarmAt,setAlarm:async value=>{alarmAt=value;}};
  const quota=new Quota({storage:{transaction:async f=>f(txn)}});
  await quota.alarm();
  assert.equal(budget.day,today);
  assert.deepEqual(budget.users,{});
  assert.equal(budget.counts.route||0,yesterday.slice(0,7)===today.slice(0,7)?1:0);
  assert.equal(alarmAt,null);
  const response=await quota.fetch(new Request("https://quota.internal/reserve",{method:"POST",body:JSON.stringify({kind:"route",uid:"new-identity"})}));
  assert.equal(response.status,204);
  assert.equal(budget.users["u:new-identity"].route,1);
  assert.equal(alarmAt,Date.parse(today+"T00:00:00Z")+86400000);
  await quota.alarm();
  assert.equal(budget.users["u:new-identity"].route,1);
});
