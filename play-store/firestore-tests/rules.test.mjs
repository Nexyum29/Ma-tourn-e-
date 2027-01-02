import {before,after,beforeEach,test} from "node:test";
import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {initializeTestEnvironment,assertFails,assertSucceeds} from "@firebase/rules-unit-testing";
import {collection,doc,getDoc,getDocs,setDoc,deleteDoc,query,where,limit,serverTimestamp} from "firebase/firestore";

let env;
const projectId="demo-hent-mat";
before(async()=>{
  if(!process.env.FIRESTORE_EMULATOR_HOST)throw Error("Emulator required; refuse production");
  env=await initializeTestEnvironment({projectId,firestore:{rules:readFileSync(new URL("../../firestore.rules",import.meta.url),"utf8")}});
});
after(async()=>await env?.cleanup());
beforeEach(async()=>{
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async context=>{
    const db=context.firestore();
    await Promise.all([
      setDoc(doc(db,"users/alice/state/native-v30"),{revision:1}),
      setDoc(doc(db,"users/alice/trips/old-trip"),{archived:true}),
      setDoc(doc(db,"users/bob/state/native-v30"),{revision:1}),
      setDoc(doc(db,"hmStatsEvents/alice-event"),{uid:"alice"}),
      setDoc(doc(db,"hmStatsEvents/bob-event"),{uid:"bob"})
    ]);
  });
});
const own=(uid="alice",verified=true)=>env.authenticatedContext(uid,{email_verified:verified}).firestore();
test("only owner can create, read or delete their deletion lock",async()=>{
  const alice=own(),bob=own("bob"),guest=env.unauthenticatedContext().firestore();
  const lock=doc(alice,"users/alice/meta/deletion");
  await assertFails(setDoc(doc(bob,"users/alice/meta/deletion"),{startedAt:serverTimestamp()}));
  await assertFails(setDoc(lock,{startedAt:serverTimestamp(),other:"invalid"}));
  await assertSucceeds(setDoc(lock,{startedAt:serverTimestamp()}));
  await assertSucceeds(getDoc(lock));
  await assertFails(getDoc(doc(bob,"users/alice/meta/deletion")));
  await assertFails(getDoc(doc(guest,"users/alice/meta/deletion")));
  await assertFails(deleteDoc(lock));
  await assertFails(setDoc(lock,{startedAt:serverTimestamp()}));
});
test("previous sessions cannot create or update after lock; owner can purge all cloud rows",async()=>{
  const first=own(),other=own(),lock=doc(first,"users/alice/meta/deletion");
  await assertSucceeds(setDoc(doc(other,"users/alice/state/native-v30"),{revision:2}));
  await assertSucceeds(setDoc(lock,{startedAt:serverTimestamp()}));
  await assertFails(setDoc(doc(other,"users/alice/state/native-v30"),{revision:3}));
  await assertFails(setDoc(doc(other,"users/alice/trips/new-trip"),{archived:true}));
  for(const name of ["state","trips"]){
    const rows=await assertSucceeds(getDocs(query(collection(first,"users","alice",name),limit(100))));
    for(const row of rows.docs)await assertSucceeds(deleteDoc(row.ref));
    assert.equal((await getDocs(collection(first,"users","alice",name))).size,0);
  }
  await assertFails(deleteDoc(doc(first,"users/bob/state/native-v30")));
  await assertSucceeds(getDoc(doc(own("bob"),"users/bob/state/native-v30")));
});
test("legacy stats queries require the authenticated UID and cannot write new events",async()=>{
  const db=own();
  const rows=await assertSucceeds(getDocs(query(collection(db,"hmStatsEvents"),where("uid","==","alice"),limit(100))));
  assert.equal(rows.size,1);
  await assertFails(getDocs(collection(db,"hmStatsEvents")));
  await assertFails(getDocs(query(collection(db,"hmStatsEvents"),where("uid","==","bob"))));
  await assertFails(deleteDoc(doc(db,"hmStatsEvents/bob-event")));
  await assertFails(setDoc(doc(db,"hmStatsEvents/new-event"),{uid:"alice"}));
  await assertSucceeds(deleteDoc(rows.docs[0].ref));
});
test("unverified account can only erase previous data after placing its own lock",async()=>{
  const db=own("alice",false);
  await assertFails(getDoc(doc(db,"users/alice/state/native-v30")));
  await assertSucceeds(setDoc(doc(db,"users/alice/meta/deletion"),{startedAt:serverTimestamp()}));
  await assertSucceeds(getDoc(doc(db,"users/alice/state/native-v30")));
  await assertSucceeds(deleteDoc(doc(db,"users/alice/state/native-v30")));
  await assertSucceeds(deleteDoc(doc(db,"hmStatsEvents/alice-event")));
});
