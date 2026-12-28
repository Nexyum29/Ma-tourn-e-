/* Hent Mat V19 – Optional personal Firebase account, local-first, revision checked. */
(async()=>{
 const $=id=>document.getElementById(id),cfg=window.HENT_FIREBASE_CONFIG;
 const status=t=>{$("accountStatus").textContent=t};
 const controls=["accountLogin","accountCreate","accountReset","accountSync","accountLogout"];
 const disabled=x=>controls.forEach(id=>$(id).disabled=x);
 const keys=["mt_stops","mt_absents","mt_log","mt_done","mt_start","mt_saved_start","mt_end","mt_endmode","mt_start_mode","mt_origin","mt_planend","mt_svc","mt_prefs","mt_nav_mute","mt_nav_flat","mt_last","mt_legacy_recovery","mt_favorites","mt_profiles"];
 const read=()=>({data:Object.fromEntries(keys.filter(k=>!["mt_favorites","mt_profiles"].includes(k)||localStorage.getItem(k)!==null).map(k=>[k,localStorage.getItem(k)])),history:JSON.parse(localStorage.getItem("mt_history")||"[]")});
 const hash=async o=>Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(JSON.stringify(o))))).map(b=>b.toString(16).padStart(2,"0")).join("");
 const apply=(s,u,rev,baseline)=>{for(const k of keys){const v=s.data[k];if(typeof v==="string")localStorage.setItem(k,v);else localStorage.removeItem(k)}localStorage.setItem("mt_history",JSON.stringify(s.history));localStorage.removeItem("mt_tour");localStorage.setItem("mt_active",Date.now());owner(u,rev,baseline);location.reload()};
 const owner=(u,rev,baseline)=>{localStorage.setItem("mt_cloud_owner",u.uid);localStorage.setItem("mt_cloud_email",u.email||"");localStorage.setItem("mt_cloud_rev",String(rev));localStorage.setItem("mt_cloud_baseline",baseline)};
 if(!cfg?.apiKey||!cfg?.projectId||!cfg?.authDomain||!cfg?.appId){status("Comptes non configurés. Tes données restent sur ce téléphone.");disabled(true);return}
 disabled(true);status("Connexion au service de comptes…");
 let auth,db,A,F,working=false,user=null,initial=false,blocked=false;
 try{const base="https://www.gstatic.com/firebasejs/10.14.1/";const [app,a,f]=await Promise.all([import(base+"firebase-app.js"),import(base+"firebase-auth.js"),import(base+"firebase-firestore.js")]);A=a;F=f;const instance=app.initializeApp(cfg);auth=A.getAuth(instance);db=F.getFirestore(instance)}catch(e){status("Service de comptes indisponible. Fonctionnement local.");return}
 const stateRef=u=>F.doc(db,"users",u.uid,"state","current");
 const tripRef=(u,id)=>F.doc(db,"users",u.uid,"trips",id);
 function err(e){const c=e.code||"";return c.includes("invalid-credential")?"Identifiants incorrects.":c.includes("email-already-in-use")?"Cette adresse est déjà utilisée.":c.includes("weak-password")?"Choisis un mot de passe d'au moins 6 caractères.":c.includes("network")?"Connexion indisponible. Réessaie.":e.message==="CONFLICT"?"Conflit : données modifiées sur un autre appareil. Aucun écrasement.":"Synchronisation impossible. Vérifie la configuration et la connexion."}
 async function fetchRemote(u){const snap=await F.getDocFromServer(stateRef(u));if(!snap.exists())return null;const doc=snap.data();if(!Array.isArray(doc.historyRefs)||doc.historyRefs.length>400||!doc.data)throw Error("Invalid account data");const history=await Promise.all(doc.historyRefs.map(async id=>{const t=await F.getDocFromServer(tripRef(u,id));if(!t.exists())throw Error("Missing history");return t.data().trip}));return {rev:doc.rev,historyRefs:doc.historyRefs,data:doc.data,history}}
 async function sync(manual=false){
  if(!user||working||!initial||blocked)return;working=true;if(manual)status("Synchronisation…");
  try{
   const u=user,local=read(),fingerprint=await hash(local),base=localStorage.getItem("mt_cloud_baseline"),rev=Number(localStorage.getItem("mt_cloud_rev")||0);
   if(localStorage.getItem("mt_cloud_owner")!==u.uid)throw Error("CONFLICT");
   if(fingerprint===base){if(manual){const remote=await fetchRemote(u);if(remote&&remote.rev!==rev){if(window.HentIsTouring?.()){status("Nouvelle version disponible. Quitte le GPS avant de restaurer.");return}if(confirm("Récupérer la dernière sauvegarde de ce compte ?")){apply(remote,u,remote.rev,await hash({data:remote.data,history:remote.history}));return}}status("Sauvegarde à jour.")}return}
   const ids=await Promise.all(local.history.map(t=>hash(t)));
   await F.runTransaction(db,async tx=>{const snap=await tx.get(stateRef(u)),remote=snap.exists()?snap.data():null;if((remote?.rev||0)!==rev)throw Error("CONFLICT");const previous=new Set(remote?.historyRefs||[]);for(let i=0;i<ids.length;i++)if(!previous.has(ids[i]))tx.set(tripRef(u,ids[i]),{trip:local.history[i]});tx.set(stateRef(u),{rev:rev+1,data:local.data,historyRefs:ids,updatedAt:F.serverTimestamp()})});
   owner(u,rev+1,fingerprint);status("Dernière sauvegarde : "+new Date().toLocaleTimeString("fr-FR",{hour:"2-digit",minute:"2-digit"}));
  }catch(e){status(err(e));if(e.message==="CONFLICT")blocked=true}finally{working=false}
 }
 A.onAuthStateChanged(auth,async u=>{
  user=u;initial=false;blocked=false;$("accountForm").hidden=!!u;$("accountConnected").hidden=!u;disabled(false);
  if(!u){status("Mode local · aucune donnée envoyée.");return}
  working=true;disabled(true);status("Vérification de la sauvegarde…");
  try{
   const remote=await fetchRemote(u),local=read(),fingerprint=await hash(local),oldOwner=localStorage.getItem("mt_cloud_owner"),base=localStorage.getItem("mt_cloud_baseline"),rev=Number(localStorage.getItem("mt_cloud_rev")||0);
   if(oldOwner&&oldOwner!==u.uid){status("Les données locales appartiennent à un autre compte. Déconnecte-toi et termine la sauvegarde de ce compte.");blocked=true;return}
   if(remote){
    const same=oldOwner===u.uid&&remote.rev===rev;
    if(same){initial=true;status("Compte connecté · "+u.email);return}
    if(oldOwner===u.uid&&fingerprint!==base){status("Conflit entre deux appareils. Aucune donnée écrasée.");blocked=true;return}
    if(window.HentIsTouring?.()||!confirm("Restaurer la tournée, l’historique et les réglages de ce compte ? Les données locales seront remplacées.")){status("Restauration refusée. Aucune synchronisation.");blocked=true;return}
    apply(remote,u,remote.rev,await hash({data:remote.data,history:remote.history}));return
   }
   if(!confirm("Activer la sauvegarde de ce téléphone dans ce compte ? Les adresses de livraison, l’historique et les réglages seront enregistrés sur Firebase.")){status("Sauvegarde non activée.");blocked=true;return}
   owner(u,0,"");initial=true;status("Compte connecté · première sauvegarde…");
  }catch(e){status(err(e));blocked=true}finally{working=false;disabled(false);if(initial)sync()}
 });
 const credentials=()=>[$("accountEmail").value.trim(),$("accountPassword").value];
 async function login(create){const [email,password]=credentials();if(!email||!password){status("Renseigne ton adresse et ton mot de passe.");return}disabled(true);try{await (create?A.createUserWithEmailAndPassword(auth,email,password):A.signInWithEmailAndPassword(auth,email,password));$("accountPassword").value=""}catch(e){status(err(e));disabled(false)}}
 $("accountLogin").onclick=()=>login(false);$("accountCreate").onclick=()=>login(true);
 $("accountReset").onclick=async()=>{const email=$("accountEmail").value.trim();if(!email){status("Saisis ton adresse e-mail.");return}try{await A.sendPasswordResetEmail(auth,email);status("Si ce compte existe, un lien de réinitialisation a été envoyé.")}catch(e){status(err(e))}};
 $("accountSync").onclick=()=>{if(blocked){status("Sauvegarde bloquée pour éviter un écrasement. Reconnecte-toi après avoir vérifié les données sur l’autre appareil.");return}sync(true)};
 $("accountLogout").onclick=async()=>{if(working||window.HentIsTouring?.()){status("Attends la fin de la sauvegarde et quitte le GPS.");return}if(initial&&!blocked){await sync(true);if(blocked||await hash(read())!==localStorage.getItem("mt_cloud_baseline")){status("Sauvegarde non terminée. Les données locales sont conservées.");return}}
 if(localStorage.getItem("mt_cloud_owner")===user?.uid){if(!confirm("Se déconnecter et retirer les données de ce compte de ce téléphone ? Vérifie que la sauvegarde est à jour."))return;if(blocked&& !confirm("La sauvegarde n’est pas à jour. Quitter malgré le risque de perdre les changements locaux ?"))return;for(const k of [...keys,"mt_history","mt_tour","mt_active","mt_cloud_owner","mt_cloud_email","mt_cloud_rev","mt_cloud_baseline"])localStorage.removeItem(k);await A.signOut(auth);location.reload()}else{await A.signOut(auth)}};
 setInterval(()=>{if(!document.hidden)sync()},15000);document.addEventListener("visibilitychange",()=>{if(!document.hidden)sync()});
})();
