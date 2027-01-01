import {test} from "node:test";
import assert from "node:assert/strict";
import worker,{verifyToken,upstream,nextQuota} from "./worker.mjs";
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
