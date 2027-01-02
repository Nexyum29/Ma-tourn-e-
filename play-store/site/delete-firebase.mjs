// Same SDK adapter used by the public page and the isolated emulator test.
export function firebaseDeletionDependencies(auth,db,A,F,report=()=>{}){
  function ensure(uid){
    if(auth.currentUser?.uid!==uid)throw Error("session_changed");
  }
  const source=(uid,kind)=>kind==="legacy-stats"
      ? F.query(F.collection(db,"hmStatsEvents"),F.where("uid","==",uid),F.limit(100))
      : F.query(F.collection(db,"users",uid,kind),F.limit(100));
  return {
      currentUid:()=>auth.currentUser?.uid,
      authTime:async uid=>{ensure(uid);return Date.parse((await A.getIdTokenResult(auth.currentUser,true)).authTime)},
      lock:async uid=>{
        ensure(uid);
        const ref=F.doc(db,"users",uid,"meta","deletion");
        await F.runTransaction(db,async tx=>{ensure(uid);const snap=await tx.get(ref);if(!snap.exists())tx.set(ref,{startedAt:F.serverTimestamp()})});
      },
      list:async(uid,kind)=>{ensure(uid);return (await F.getDocsFromServer(source(uid,kind))).docs},
      remove:async(uid,kind,rows)=>{
        ensure(uid);
        const batch=F.writeBatch(db);
        for(const row of rows){
          const expected=kind==="legacy-stats"?"hmStatsEvents/":"users/"+uid+"/"+kind+"/";
          if(!row.ref.path.startsWith(expected)||(kind==="legacy-stats"&&row.data().uid!==uid))throw Error("wrong_owner");
          batch.delete(row.ref);
        }
        ensure(uid);await batch.commit();
      },
      closeIdentity:async uid=>{ensure(uid);await A.deleteUser(auth.currentUser)},
      report
    };
}
