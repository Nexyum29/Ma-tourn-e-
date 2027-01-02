import test from "node:test";
import assert from "node:assert/strict";
import {eraseAccount} from "./delete-core.mjs";
const ts=1000000;
function fixture({failAt,expired=false,change=false}={}){
  const events=[], docs={"legacy-stats":["s1"],trips:["t1","t2"],state:["a1","a2"]};
  let active="own",closed=false;
  const dependencies={
    currentUid:()=>active,authTime:async()=>expired?0:ts,
    lock:async uid=>{assert.equal(uid,"own");events.push("lock")},
    list:async(uid,kind)=>{assert.equal(uid,"own");events.push("list-"+kind);return docs[kind].slice()},
    remove:async(uid,kind,rows)=>{assert.equal(uid,"own");events.push("remove-"+kind);if(kind===failAt)throw Error("offline");docs[kind]=docs[kind].filter(x=>!rows.includes(x));if(change)active="other"},
    closeIdentity:async uid=>{assert.equal(uid,"own");assert.ok(Object.values(docs).every(a=>a.length===0));closed=true;events.push("close")}
  };
  return {events,docs,dependencies,closed:()=>closed};
}
const run=(f,confirmed=true,uid="own")=>eraseAccount({uid,confirmed,dependencies:f.dependencies,now:()=>ts});
test("no destructive operation without explicit confirmation",async()=>{const f=fixture();await assert.rejects(run(f,false),/not_confirmed/);assert.deepEqual(f.events,[])});
test("refuse any other authenticated account",async()=>{const f=fixture();await assert.rejects(run(f,true,"other"),/session_changed/);assert.deepEqual(f.events,[])});
test("fresh authentication, lock, purge all collections, then close identity",async()=>{const f=fixture();await run(f);assert.equal(f.events[0],"lock");assert.equal(f.events.at(-1),"close");assert.equal(f.closed(),true)});
test("failure when deleting trips never deletes identity",async()=>{const f=fixture({failAt:"trips"});await assert.rejects(run(f),/offline/);assert.equal(f.closed(),false);assert.equal(f.events[0],"lock")});
test("expired authentication does not lock or erase",async()=>{const f=fixture({expired:true});await assert.rejects(run(f),/reauth_required/);assert.deepEqual(f.events,[])});
test("identity change mid-process stops remaining deletions",async()=>{const f=fixture({change:true});await assert.rejects(run(f),/session_changed/);assert.equal(f.closed(),false);assert.ok(f.docs.trips.length>0)});
test("retry interrupted deletion on same identity",async()=>{const f=fixture({failAt:"trips"});await assert.rejects(run(f),/offline/);f.dependencies.remove=async(uid,kind,rows)=>{f.docs[kind]=f.docs[kind].filter(x=>!rows.includes(x));};await run(f);assert.equal(f.closed(),true)});
test("malformed batch stops before closing identity",async()=>{const f=fixture();f.dependencies.list=async()=>Array(101).fill("x");await assert.rejects(run(f),/invalid_batch/);assert.equal(f.closed(),false)});
