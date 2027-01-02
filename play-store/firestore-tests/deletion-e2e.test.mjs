import {test} from "node:test";
import assert from "node:assert/strict";
import {initializeApp,deleteApp} from "firebase/app";
import * as A from "firebase/auth";
import * as F from "firebase/firestore";
import {initializeTestEnvironment} from "@firebase/rules-unit-testing";
import {readFileSync} from "node:fs";
import {randomUUID} from "node:crypto";
import {eraseAccount} from "../site/delete-core.mjs";
import {firebaseDeletionDependencies} from "../site/delete-firebase.mjs";

test("the public page adapter erases a disposable Firebase identity and its data only",async()=>{
  // Hard guard: no production project, no actual users or credentials.
  assert.equal(process.env.FIRESTORE_EMULATOR_HOST,"127.0.0.1:8080");
  assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST,"127.0.0.1:9099");
  const projectId="demo-hent-mat";
  const env=await initializeTestEnvironment({projectId,firestore:{rules:readFileSync(new URL("../../firestore.rules",import.meta.url),"utf8")}});
  const app=initializeApp({projectId,apiKey:"demo-key",authDomain:"demo-hent-mat.firebaseapp.com"},"e2e-"+randomUUID());
  try{
    const auth=A.getAuth(app);
    A.connectAuthEmulator(auth,"http://127.0.0.1:9099",{disableWarnings:true});
    await A.setPersistence(auth,A.inMemoryPersistence);
    const db=F.getFirestore(app);
    F.connectFirestoreEmulator(db,"127.0.0.1",8080);
    const email="delete-"+randomUUID()+"@example.invalid", password=randomUUID();
    const {user}=await A.createUserWithEmailAndPassword(auth,email,password);
    const uid=user.uid, other="keep-"+randomUUID();
    const owned=["users/"+uid+"/state/native-v30","users/"+uid+"/trips/past","hmStatsEvents/"+uid];
    const others=["users/"+other+"/state/native-v30","users/"+other+"/trips/past","hmStatsEvents/"+other];
    await env.withSecurityRulesDisabled(async context=>{
      const admin=context.firestore();
      for(const path of owned)await F.setDoc(F.doc(admin,path),{uid,fixture:true});
      for(const path of others)await F.setDoc(F.doc(admin,path),{uid:other,fixture:true});
    });
    const deps=firebaseDeletionDependencies(auth,db,A,F);
    await eraseAccount({uid,confirmed:true,dependencies:deps});
    assert.equal(auth.currentUser,null);
    await assert.rejects(A.signInWithEmailAndPassword(auth,email,password),
      e=>["auth/user-not-found","auth/invalid-credential","auth/invalid-login-credentials"].includes(e.code));
    await env.withSecurityRulesDisabled(async context=>{
      const admin=context.firestore();
      for(const path of owned)assert.equal((await F.getDoc(F.doc(admin,path))).exists(),false,path);
      for(const path of others)assert.equal((await F.getDoc(F.doc(admin,path))).exists(),true,path);
      assert.equal((await F.getDoc(F.doc(admin,"users/"+uid+"/meta/deletion"))).exists(),true);
    });
  }finally{await deleteApp(app);await env.cleanup();}
});
