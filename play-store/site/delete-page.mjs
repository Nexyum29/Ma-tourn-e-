import {eraseAccount} from "./delete-core.mjs";
const $=id=>document.getElementById(id);
const status=message=>{$("delete-status").textContent=message};
let busy=false;
if(window.HENT_ACCOUNT_DELETION_ENABLED===true){
  try{
    const prefix="https://www.gstatic.com/firebasejs/10.14.1/";
    const [app,A,F]=await Promise.all([
      import(prefix+"firebase-app.js"),import(prefix+"firebase-auth.js"),import(prefix+"firebase-firestore.js")
    ]);
    const instance=app.initializeApp(window.HENT_FIREBASE_CONFIG);
    const auth=A.getAuth(instance),db=F.getFirestore(instance);
    auth.languageCode="fr";
    await A.setPersistence(auth,A.inMemoryPersistence);
    let account=null;
    const setBusy=value=>{
      busy=value;
      for(const field of $("self-service").querySelectorAll("button,input"))field.disabled=value;
      $("erase").disabled=value||!$("accept").checked||!account;
    };
    function show(user){
      account=user;
      $("sign-in").hidden=!!user;$("confirmation").hidden=!user;
      $("identity").textContent=user?.email||"";$("accept").checked=false;
      $("password").value="";
      setBusy(false);
    }
    function ensure(uid){
      if(auth.currentUser?.uid!==uid||account?.uid!==uid)throw Error("session_changed");
    }
    async function signIn(operation){
      if(busy)return;
      setBusy(true);status("Vérification de ton identité…");
      try{
        const result=await operation();
        show(result.user);
        status("Vérifie l’adresse du compte avant de confirmer.");
      }catch{
        show(null);status("Connexion impossible. Vérifie ton compte ou contacte l’assistance.");
      }finally{$("password").value="";setBusy(false)}
    }
    const source=(uid,kind)=>kind==="legacy-stats"
      ? F.query(F.collection(db,"hmStatsEvents"),F.where("uid","==",uid),F.limit(100))
      : F.query(F.collection(db,"users",uid,kind),F.limit(100));
    const deps={
      currentUid:()=>auth.currentUser?.uid,
      authTime:async uid=>{ensure(uid);return Date.parse((await A.getIdTokenResult(account,true)).authTime)},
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
      closeIdentity:async uid=>{ensure(uid);await A.deleteUser(account)},
      report:kind=>status(kind==="closing"?"Clôture du compte…":"Suppression des données sauvegardées…")
    };
    $("self-service").hidden=false;
    show(null);status("Connecte-toi au compte à supprimer.");
    $("login").addEventListener("submit",event=>{
      event.preventDefault();
      const email=$("email").value.trim(),password=$("password").value;
      void signIn(()=>A.signInWithEmailAndPassword(auth,email,password));
      $("password").value="";
    });
    $("google").addEventListener("click",()=>void signIn(()=>A.signInWithPopup(auth,new A.GoogleAuthProvider())));
    $("accept").addEventListener("change",()=>{$("erase").disabled=busy||!$("accept").checked});
    $("cancel").addEventListener("click",async()=>{
      if(busy)return;
      try{await A.signOut(auth);show(null);status("Déconnecté.")}
      catch{status("Ferme cette page pour te déconnecter.")}
    });
    $("erase").addEventListener("click",async()=>{
      if(busy||!account||!$("accept").checked)return;
      const uid=account.uid;
      setBusy(true);
      try{
        await eraseAccount({uid,confirmed:true,dependencies:deps});
        $("sign-in").hidden=true;$("confirmation").hidden=true;account=null;
        status("Le compte Firebase et les sauvegardes Hent Mat ont été supprimés. Efface aussi les copies locales sur tes appareils. Contacte l’assistance si nécessaire pour les données techniques restantes.");
      }catch(e){
        if(e.message==="reauth_required"||e.code==="auth/requires-recent-login"){
          await A.signOut(auth).catch(()=>{});show(null);
          status("Reconnecte-toi au même compte pour poursuivre la suppression.");
        }else{
          show(auth.currentUser);
          status("Suppression non terminée. Réessaie avec le même compte ou contacte l’assistance. Si le verrou a été créé, la synchronisation reste bloquée pour empêcher la réapparition des données.");
        }
      }finally{setBusy(false)}
    });
  }catch{status("Service indisponible. Contacte l’assistance.")}
}
