/* Hent Mat V25 – compte individuel, démarrage protégé et configuration initiale. */
(async()=>{
 'use strict';
 const $=id=>document.getElementById(id),cfg=window.HENT_FIREBASE_CONFIG;
 const keys=["mt_stops","mt_absents","mt_log","mt_done","mt_start","mt_saved_start","mt_end","mt_endmode","mt_start_mode","mt_origin","mt_planend","mt_svc","mt_prefs","mt_nav_mute","mt_nav_flat","mt_last","mt_legacy_recovery","mt_favorites","mt_profiles","mt_profile","mt_stats_share","mt_opt_zones","mt_access_memory"];
 const optionalKeys=new Set(["mt_favorites","mt_profiles","mt_profile","mt_opt_zones","mt_access_memory"]);
 let historyRaw=null,historyParsed=[];const read=()=>{const raw=localStorage.getItem("mt_history");if(raw!==historyRaw){historyRaw=raw;historyParsed=parse(raw,[])}return {data:Object.fromEntries(keys.map(k=>[k,localStorage.getItem(k)]).filter(([k,v])=>!optionalKeys.has(k)||v!==null)),history:historyParsed}};
 const parse=(s,f)=>{try{return JSON.parse(s)||f}catch{return f}};
 let hashLastText=null,hashLastPromise=null;const hash=async o=>{const serialized=JSON.stringify(o);if(serialized===hashLastText&&hashLastPromise)return hashLastPromise;hashLastText=serialized;const promise=crypto.subtle.digest("SHA-256",new TextEncoder().encode(serialized)).then(buf=>Array.from(new Uint8Array(buf)).map(b=>b.toString(16).padStart(2,"0")).join(""));hashLastPromise=promise;try{return await promise}catch(e){if(hashLastPromise===promise){hashLastText=null;hashLastPromise=null}throw e}};
 const get=k=>localStorage.getItem(k),set=(k,v)=>localStorage.setItem(k,v);
 const status=t=>{$("welcomeStatus").textContent=t;$("accountStatus").textContent=t};
 const owner=()=>get("mt_cloud_owner");
 const completeFor=u=>owner()===u.uid&&get("mt_cloud_ready")===u.uid;
 const remember=(u,rev,baseline,confirmed=true)=>{set("mt_cloud_owner",u.uid);set("mt_cloud_email",u.email||"");set("mt_cloud_rev",String(rev));set("mt_cloud_baseline",baseline);set("mt_cloud_ready",u.uid);if(confirmed)set("mt_cloud_sync_at",String(Date.now()))};
 const apply=async(s,u)=>{
  if(auth.currentUser?.uid!==u.uid)throw Error("CONFLICT");
  const all=[...keys,"mt_history","mt_offline_legs","mt_validation_pending","mt_tour","mt_active","mt_cloud_owner","mt_cloud_email","mt_cloud_rev","mt_cloud_baseline","mt_cloud_ready","mt_cloud_sync_at"], before=all.map(k=>[k,get(k)]);
  try{for(const k of keys){const v=s.data[k];if(typeof v==="string")set(k,v);else localStorage.removeItem(k)}set("mt_history",JSON.stringify(s.history));localStorage.removeItem("mt_offline_legs");localStorage.removeItem("mt_validation_pending");localStorage.removeItem("mt_tour");set("mt_active",Date.now());remember(u,s.rev,await hash(read()))}
  catch(e){for(const k of all)localStorage.removeItem(k);for(const [k,v] of before)if(v!==null)set(k,v);throw e}
 };
 const hasLocal=s=>s.history.length>0||keys.some(k=>{const x=s.data[k];return x!==null&&x!==undefined&&!["[]","null","0",""].includes(x)});
 function preserveLocal(s){if(!hasLocal(s))return;const old=parse(get("mt_v23_local_recovery"),[]);old.push({at:Date.now(),snapshot:s});set("mt_v23_local_recovery",JSON.stringify(old))}
 const clearAccount=()=>{for(const k of [...keys,"mt_history","mt_offline_legs","mt_validation_pending","mt_tour","mt_active","mt_cloud_owner","mt_cloud_email","mt_cloud_rev","mt_cloud_baseline","mt_cloud_ready","mt_cloud_sync_at"])localStorage.removeItem(k)};
 const validConfig=!!(cfg?.apiKey&&cfg?.projectId&&cfg?.authDomain&&cfg?.appId);
 const externalDelete=new URLSearchParams(location.search).get("account")==="delete";
 let auth,db,A,F,user=null,initial=false,working=false,blocked=false,booted=false,authReady=false,create=false,setupStep=0,setupPicker=null,setupZone=HentZone.normalize(null),theme="hent",initialLocal=null,points={},busyAuth=false,restoring=null,authEpoch=0,signingOut=false,autoVerify=false,verifySentAt=0,securityMode="",deletionPending=false,setupVehicle="arrow";
 if(externalDelete){$("welcomeTitle").textContent="Supprimer ton compte Hent Mat";$("welcomeAuth").querySelector(".welcome-copy").textContent="Connecte-toi au compte à supprimer. Aucun nouveau compte ne sera créé."; $("welcomeCreateTab").hidden=true;}

 const chooseTheme=t=>{theme=t;const actual=window.HentEffectiveTheme(t);document.body.dataset.theme=actual;document.body.classList.toggle("pref-dark",["midnight","contrast"].includes(actual));window.Android?.appearanceTheme?.(["midnight","contrast"].includes(actual));for(const b of $("setupThemes").children)b.setAttribute("aria-pressed",String(b.dataset.theme===t))};
 let authAction="",resetUntil=Math.min(Date.now()+60000,Number(sessionStorage.getItem("hm_reset_until"))||0),resetTimer=null;
 const feedback=(id,text,tone="error")=>{const el=$(id);el.textContent=text;el.dataset.tone=tone;el.hidden=!text;};
 const clearFeedback=()=>{for(const id of ["authFeedback","resetFeedback","googleFeedback"])feedback(id,"");for(const id of ["welcomeEmail","welcomePassword","welcomeConfirm"])$(id).removeAttribute("aria-invalid");};
 function setFeedback(id,text,tone="error"){clearFeedback();feedback(id,text,tone);status(text)}
 const resetCountdown=()=>{const left=Math.max(0,Math.ceil((resetUntil-Date.now())/1000));$("welcomeReset").disabled=!validConfig||!authReady||busyAuth||left>0;$("welcomeReset").textContent=authAction==="reset"&&busyAuth?"Envoi…":left>0?"Renvoyer dans "+left+" s":"Mot de passe oublié ?";if(!left&&resetTimer){clearInterval(resetTimer);resetTimer=null}};
 const beginResetCooldown=()=>{resetUntil=Date.now()+60000;sessionStorage.setItem("hm_reset_until",String(resetUntil));if(resetTimer)clearInterval(resetTimer);resetTimer=setInterval(resetCountdown,500);resetCountdown()};
 const syncBtns=()=>{for(const id of ["welcomeSubmit","welcomeGoogle"])$(id).disabled=!validConfig||!authReady||busyAuth;for(const id of ["welcomeLoginTab","welcomeCreateTab","welcomeEmail","welcomePassword","welcomeConfirm","welcomePasswordToggle"])$(id).disabled=busyAuth;$("welcomeSubmit").setAttribute("aria-busy",String(busyAuth&&authAction==="login"));$("welcomeGoogle").setAttribute("aria-busy",String(busyAuth&&authAction==="google"));resetCountdown()};
 if(resetUntil>Date.now())resetTimer=setInterval(resetCountdown,500);
 $("welcomePasswordToggle").onclick=()=>{const input=$("welcomePassword"),show=input.type==="password";input.type=show?"text":"password";$("welcomePasswordToggle").textContent=show?"Masquer":"Afficher";$("welcomePasswordToggle").setAttribute("aria-pressed",String(show));$("welcomePasswordToggle").setAttribute("aria-label",show?"Masquer le mot de passe":"Afficher le mot de passe")};
 for(const id of ["welcomeEmail","welcomePassword","welcomeConfirm"])$(id).addEventListener("input",()=>{$(id).removeAttribute("aria-invalid");feedback("authFeedback","")});
 const tab=(v)=>{clearFeedback();create=v;$("welcomeLoginTab").setAttribute("aria-pressed",String(!v));$("welcomeCreateTab").setAttribute("aria-pressed",String(v));$("welcomeConfirmWrap").hidden=!v;$("welcomeConfirm").required=v;$("welcomePassword").autocomplete=v?"new-password":"current-password";$("welcomePassword").minLength=v?8:0;$("welcomeSubmit").textContent=v?"Créer mon compte":"Se connecter";$("welcomeReset").hidden=v;$("welcomeConfirm").value=""};
 $("welcomeLoginTab").onclick=()=>tab(false);$("welcomeCreateTab").onclick=()=>tab(true);

 // Native Google sign-in uses an origin-restricted WebMessageListener, not an
 // embedded OAuth page. Standard browsers use Firebase's popup authentication.
 const embedded=!!window.Android||/\bwv\b|MaTournee\/|HentMat\//i.test(navigator.userAgent);
 const googleNative=()=>typeof window.HentGoogleNative?.postMessage==="function";
 const hasProvider=(u,id)=>Array.isArray(u?.providerData)?u.providerData.some(p=>p.providerId===id):id==="password"; // older offline/mock records
 const googleProvider=()=>{const p=new A.GoogleAuthProvider();p.setCustomParameters({prompt:"select_account"});return p};
 const webClientId=window.HENT_GOOGLE_CLIENT_ID||"";
 function nativeToken(){
  if(!googleNative()||!webClientId)throw Object.assign(Error("Google Android indisponible"),{code:"auth/native-unavailable"});
  return new Promise((resolve,reject)=>{
   const id=crypto.randomUUID?.()||Array.from(crypto.getRandomValues(new Uint32Array(4))).join("-");
   const finish=(ok,value)=>{clearTimeout(timer);window.HentGoogleNative.onmessage=null;ok?resolve(value):reject(Object.assign(Error(value),{code:value}))};
   const timer=setTimeout(()=>finish(false,"auth/native-timeout"),180000);
   window.HentGoogleNative.onmessage=e=>{let v;try{v=JSON.parse(e.data)}catch{return}if(v.id!==id)return;if(v.token&&typeof v.token==="string")finish(true,v.token);else finish(false,v.code||"auth/native-unavailable")};
   try{window.HentGoogleNative.postMessage(JSON.stringify({id}))}catch{finish(false,"auth/native-unavailable")}
  })
 }
 async function googleOperation(mode,u){
  if(embedded){
   const credential=A.GoogleAuthProvider.credential(await nativeToken());
   if(mode==="login")return A.signInWithCredential(auth,credential);
   if(mode==="link")return A.linkWithCredential(u,credential);
   return A.reauthenticateWithCredential(u,credential)
  }
  const provider=googleProvider();
  if(mode==="login")return A.signInWithPopup(auth,provider);
  if(mode==="link")return A.linkWithPopup(u,provider);
  return A.reauthenticateWithPopup(u,provider)
 }
 function updateProviders(){
  const g=hasProvider(user,"google.com"),password=hasProvider(user,"password");
  $("accountGoogleProvider").hidden=!g;$("accountGoogleLink").hidden=!user||g;
  $("accountPasswordChange").hidden=!password;
 }
 // Only a tiny, locally-selected JPEG thumbnail is stored with the existing
 // private account documents. No remote photo URL, metadata or Google access token.
 const photoOK=v=>typeof v==="string"&&v.length<=42000&&/^data:image\/jpeg;base64,[A-Za-z0-9+/=]+$/.test(v);
 const cleanName=v=>String(v||"").replace(/[\u0000-\u001f\u007f]/g,"").trim().slice(0,40);
 const profile=()=>{const p=parse(get("mt_profile"),{});return {firstName:cleanName(p.firstName),photo:photoOK(p.photo)?p.photo:""}};
 const nameInitial=(name,email)=>Array.from(name||email||"H")[0].toLocaleUpperCase("fr-FR");
 function avatar(id,p){const el=$(id);el.replaceChildren();if(p.photo){const img=document.createElement("img");img.alt="";img.src=p.photo;el.append(img)}else el.textContent=nameInitial(p.firstName,user?.email)}
 function renderProfile(){
  const p=profile(),connected=!!user&&booted;
  $("drawerAvatar").hidden=!connected;$("meName").textContent=connected&&p.firstName?p.firstName:"Mon compte";$("meMail").textContent=connected?user.email||"Compte connecté":"Mode local";
  if(connected){avatar("drawerAvatar",p);avatar("accountAvatar",p);$("accountDisplayName").textContent=p.firstName||"Mon profil";$("accountEmail").textContent=user.email||"";updateProviders()}
 }
 window.HentRenderProfile=renderProfile;
 const profileDialog=$("profileEdit");let draftProfile=null,photoVersion=0,photoWorking=false;
 function editPreview(){if(!draftProfile)return;avatar("profileEditAvatar",{...draftProfile,firstName:cleanName($("profileFirstName").value)});$("profilePhotoRemove").hidden=!draftProfile.photo}
 function closeProfile(){photoVersion++;photoWorking=false;draftProfile=null;profileDialog.close();$("profilePhoto").value="";$("profileEditSave").disabled=false}
 $("profileEditOpen").onclick=()=>{if(!user||!initial||deletionPending)return;draftProfile=profile();$("profileFirstName").value=draftProfile.firstName;$("profileEditStatus").textContent="";$("profilePhoto").value="";editPreview();profileDialog.showModal()};
 $("profileEditCancel").onclick=closeProfile;profileDialog.addEventListener("cancel",e=>{e.preventDefault();closeProfile()});
 profileDialog.addEventListener("close",()=>{photoVersion++;draftProfile=null;photoWorking=false;$("profileEditSave").disabled=false});
 $("profileFirstName").oninput=editPreview;
 $("profilePhotoRemove").onclick=()=>{if(!draftProfile)return;photoVersion++;photoWorking=false;$("profileEditSave").disabled=false;draftProfile.photo="";$("profilePhoto").value="";$("profileEditStatus").textContent="";editPreview()};
 $("profilePhoto").onchange=async()=>{
  const file=$("profilePhoto").files?.[0];if(!file||!draftProfile)return;const version=++photoVersion;
  if(file.size>12*1024*1024){photoWorking=false;$("profileEditSave").disabled=false;$("profileEditStatus").textContent="Photo trop volumineuse (12 Mo maximum).";return}
  photoWorking=true;$("profileEditSave").disabled=true;$("profileEditStatus").textContent="Préparation de la photo…";
  const url=URL.createObjectURL(file);
  try{
   const img=new Image();img.src=url;await img.decode();if(version!==photoVersion||!draftProfile)return;
   if(!img.naturalWidth||!img.naturalHeight||img.naturalWidth*img.naturalHeight>50000000)throw Error();
   const c=document.createElement("canvas"),n=160;c.width=c.height=n;const ctx=c.getContext("2d");ctx.fillStyle="#ffffff";ctx.fillRect(0,0,n,n);const side=Math.min(img.naturalWidth,img.naturalHeight);ctx.drawImage(img,(img.naturalWidth-side)/2,(img.naturalHeight-side)/2,side,side,0,0,n,n);
   let photo=c.toDataURL("image/jpeg",.82);for(let q=.7;!photoOK(photo)&&q>=.25;q-=.15)photo=c.toDataURL("image/jpeg",q);
   if(!photoOK(photo))throw Error();draftProfile.photo=photo;$("profileEditStatus").textContent="Photo prête.";editPreview()
  }catch{if(version===photoVersion)$("profileEditStatus").textContent="Photo illisible. Choisis une autre image JPG ou PNG."}
  finally{URL.revokeObjectURL(url);if(version===photoVersion){photoWorking=false;$("profileEditSave").disabled=false;$("profilePhoto").value=""}}
 };
 $("profileEditForm").onsubmit=e=>{e.preventDefault();if(!draftProfile||photoWorking||!user||owner()!==user.uid||deletionPending)return;try{set("mt_profile",JSON.stringify({firstName:cleanName($("profileFirstName").value),photo:draftProfile.photo}));closeProfile();renderProfile();syncState("pending");status("Profil enregistré sur cet appareil.");sync()}catch{$("profileEditStatus").textContent="Stockage local insuffisant. Le profil précédent est conservé."}};
 // Keep account status messages separate from the automatic sync indicator.
 let syncStateName="checking",dirtyCheck=false,actualSync=false,remoteAhead=false;
 const syncLabels={checking:"Vérification…",pending:"Modifications à sauvegarder",syncing:"Synchronisation en cours",ready:"Sauvegarde à jour",offline:"Hors connexion",error:"Sauvegarde à réessayer",blocked:"Synchronisation bloquée",remote:"Sauvegarde distante disponible"};
 function syncState(state){
  syncStateName=state;const on=!!user&&initial&&!deletionPending;
  $("syncTop").hidden=!on;$("accountAutoSync").dataset.state=state;$("syncTop").dataset.state=state;
  $("accountSyncLabel").textContent=syncLabels[state]||syncLabels.checking;
  const last=Number(get("mt_cloud_sync_at")||0),date=last?new Date(last):null;
  $("accountSyncLast").textContent=date?"Dernière confirmation : "+date.toLocaleString("fr-FR",{day:"2-digit",month:"2-digit",hour:"2-digit",minute:"2-digit"}):"Aucune confirmation sur cet appareil";
  const label="Synchronisation automatique : "+(syncLabels[state]||"Vérification");$("syncTop").setAttribute("aria-label",label);$("syncTop").title=label;
 }
 async function inspectSync(){
  if(!user||!initial||dirtyCheck||actualSync||deletionPending)return;
  if(blocked){syncState("blocked");return}if(!navigator.onLine){syncState("offline");return}
  const u=user;dirtyCheck=true;
  try{const same=await hash(read())===get("mt_cloud_baseline");if(user===u&&!actualSync&&!working&&!blocked){if(!same)syncState(syncStateName==="error"?"error":"pending");else if(remoteAhead)syncState("remote");else if(syncStateName!=="error")syncState("ready")}}catch{if(!actualSync)syncState("error")}finally{dirtyCheck=false}
 }
 $("syncTop").onclick=()=>{$("menuBtn").click();$("accountBtn").click()};
 window.addEventListener("offline",()=>{if(initial)syncState("offline")});
 // Optional minimal telemetry; separate from personal trip storage.
 // No network access before explicit account consent. No addresses or coordinates.
 let statsBusy=false,statsNext=0;
 function statsToggleUI(message){
   const button=$("statsShare"),status=$("statsShareStatus");if(!button||!status)return;
   const enabled=window.HentStatsCollector?.eligible(get("mt_stats_share"))===true;
   button.textContent=enabled?"Arrêter et supprimer mes statistiques":"Activer le partage de statistiques";
   if(message!==undefined)status.textContent=message;
   else status.textContent=enabled?"Partage facultatif activé.":"Désactivé.";
 }
 function statsCacheKey(u){return "hm_stats_sent_"+u.uid}
 function statsOffKey(u){return "hm_stats_off_confirmed_"+u.uid}
 async function removeStats(u){
   // Owner-only query; account deletion lock prevents new documents.
   for(let i=0;i<30;i++){
     const rows=await F.getDocsFromServer(F.query(F.collection(db,"hmStatsEvents"),F.where("uid","==",u.uid),F.limit(100)));
     if(rows.empty)return;
     const batch=F.writeBatch(db);rows.docs.forEach(d=>batch.delete(d.ref));await batch.commit();
   }
   throw Error("Statistiques restantes à supprimer. Réessaie.");
 }
 async function statsAfterSync(u,snapshot){
   if(statsBusy||Date.now()<statsNext||!window.HentStatsCollector||!u?.emailVerified||auth.currentUser?.uid!==u.uid||!completeFor(u)||deletionPending||!navigator.onLine)return;
   const consent=snapshot?.data?.mt_stats_share;
   // Only the confirmed, synced consent authorizes publication.
   if(consent!==get("mt_stats_share")||(!window.HentStatsCollector.eligible(consent)&&consent!=="off"))return;
   if(consent==="off"&&get(statsOffKey(u))==="1")return;
   statsBusy=true;statsNext=Date.now()+60000;
   try{
     if(consent==="off"){
       await removeStats(u);if(auth.currentUser?.uid===u.uid&&get("mt_stats_share")==="off"){set(statsOffKey(u),"1");localStorage.removeItem(statsCacheKey(u));statsToggleUI("Partage désactivé ; relevés supprimés.")}return;
     }
     const cached=parse(get(statsCacheKey(u)),{}),sent=new Set(cached.consent===consent&&Array.isArray(cached.ids)?cached.ids:[]);
     const rows=window.HentStatsCollector.records(u.uid,consent,snapshot.history);
     // One activity marker per day, one closed-trip record; never one write per stop.
     const unsent=rows.filter(x=>!sent.has(x.id)).slice(0,8);
     if(!unsent.length){statsToggleUI("Partage activé · relevés à jour.");return}
     if(auth.currentUser?.uid!==u.uid||get("mt_stats_share")!==consent||deletionPending)return;
     const batch=F.writeBatch(db);
     unsent.forEach(x=>batch.set(F.doc(db,"hmStatsEvents",x.id),{...x.data,updatedAt:F.serverTimestamp()}));
     await batch.commit();
     if(auth.currentUser?.uid===u.uid&&get("mt_stats_share")===consent){unsent.forEach(x=>sent.add(x.id));set(statsCacheKey(u),JSON.stringify({consent,ids:[...sent].slice(-600)}));localStorage.removeItem(statsOffKey(u));statsToggleUI("Partage activé · relevés enregistrés.")}
   }catch(e){if(auth.currentUser?.uid===u.uid)statsToggleUI(consent==="off"?"Retrait en attente de connexion ou de configuration.":"Relevés en attente ; tes livraisons ne sont pas affectées.")}
   finally{statsBusy=false}
 }
 // One clear choice at first connected use, never preselected or auto-enabled.
 let statsPromptPending=false;
 async function maybePromptStats(u){
   if(!u||!u.emailVerified||statsPromptPending||working||!initial||!completeFor(u)
     ||auth.currentUser?.uid!==u.uid||get("mt_stats_share")!==null||deletionPending
     ||document.hidden||accountConfirm.open||profileDialog.open||!$("accountSecurity").hidden
     ||window.HentIsTouring?.()||!window.HentStatsCollector)return;
   statsPromptPending=true;
   const cancel=$("accountConfirmCancel"),oldLabel=cancel.textContent;
   try{
     cancel.textContent="Non merci";
     const yes=await askAccount("Participer aux statistiques Hent Mat ?",
       "Tu peux aider à mesurer l’utilisation de Hent Mat en partageant le nombre de tournées clôturées, d’arrêts et de colis, le jour d’utilisation et la version de l’application. Aucun nom, adresse ou trajet n’est partagé. C’est facultatif : le GPS reste disponible quel que soit ton choix. Tu pourras retirer ton accord dans Mon compte.",
       "Autoriser",false);
     if(auth.currentUser?.uid!==u.uid||!completeFor(u)||get("mt_stats_share")!==null)return;
     // A negative choice is recorded as such; no stats writes are made.
     set("mt_stats_share",yes?String(Date.now()):"declined");
     if(yes){localStorage.removeItem(statsOffKey(u));localStorage.removeItem(statsCacheKey(u));statsNext=0;}
     statsToggleUI(yes?"Choix enregistré, synchronisation en cours.":"Partage désactivé : aucun relevé envoyé.");
     sync();
   }finally{cancel.textContent=oldLabel;statsPromptPending=false}
 }
 $("statsShare").onclick=async()=>{
   if(!user||!initial||working||statsBusy||deletionPending||window.HentIsTouring?.()){statsToggleUI("Quitte le GPS et attends la fin de la sauvegarde.");return}
   const u=user,enabled=window.HentStatsCollector?.eligible(get("mt_stats_share"))===true;
   const ok=await askAccount(enabled?"Arrêter le partage ?":"Partager tes compteurs ?",
     enabled?"Tes relevés statistiques seront supprimés en ligne dès synchronisation. Ton historique privé ne sera pas modifié.":"À partir de maintenant, les comptes de tournées, arrêts et colis ainsi que le jour d’utilisation et la version pourront alimenter des totaux. Aucun nom, adresse ou trajet n’est partagé. Tu peux retirer ton accord quand tu veux.",
     enabled?"Arrêter et supprimer":"Activer",enabled);
   if(!ok||auth.currentUser?.uid!==u.uid)return;
   set("mt_stats_share",enabled?"off":String(Date.now()));localStorage.removeItem(statsOffKey(u));localStorage.removeItem(statsCacheKey(u));statsNext=0;statsToggleUI("Enregistrement du choix…");sync();
 };

 function bootApp(u=null,message=""){
  if(booted)return;
  if(window.HentRecoverValidation?.()===false){status("Une livraison attend sa récupération. Libère de l’espace puis réessaie ; les données sont conservées.");$("welcomeRetry").hidden=false;return}
  $("accountVerified").textContent=u?"Adresse e-mail vérifiée ✓":"";
  setupPicker?.destroy();setupPicker=null;document.body.classList.remove("account-setup-zone");gateMode("wait");status("Préparation de la carte…");
  $("accountForm").hidden=!!u;$("accountConnected").hidden=!u;$("accountDelete").hidden=!u;booted=true;initial=!!u;
  Promise.resolve().then(()=>window.HentBoot()).then(()=>{
    document.body.classList.remove("account-gated");$("welcomeScreen").hidden=true;renderProfile();statsToggleUI();syncState(!navigator.onLine?"offline":blocked?"blocked":"checking");inspectSync();status(message||(u?"Compte connecté":"Mode local · aucune donnée envoyée."));if(u)setTimeout(()=>{void maybePromptStats(u)},350);
  }).catch(()=>{$("welcomeLoading").hidden=true;status("Impossible de préparer la carte. Tes données sont conservées.");$("welcomeRetry").hidden=false;$("welcomeRetry").onclick=()=>location.reload()});
 }
 function gateMode(mode){$("welcomeLoading").hidden=mode!=="wait";clearFeedback();$("welcomeAuth").hidden=mode!=="auth";$("welcomeSetup").hidden=mode!=="setup";$("welcomeVerify").hidden=mode!=="verify";$("welcomeRetry").hidden=true;$("welcomeRestore").hidden=true;$("welcomeSignOut").hidden=!user;$("welcomeDelete").hidden=!user;$("welcomeClearLocal").hidden=!!user||!owner();$("welcomeLocal").hidden=true}
 // Confirmation intégrée, commune à toutes les actions sensibles du compte.
 const accountConfirm=$("accountConfirm");let confirmResolve=null,logoutPending=false;
 function finishConfirmation(ok){if(!confirmResolve)return;const resolve=confirmResolve;confirmResolve=null;accountConfirm.close();resolve(ok)}
 function askAccount(title,message,action,danger=false){if(confirmResolve||accountConfirm.open)return Promise.resolve(false);$("accountConfirmTitle").textContent=title;$("accountConfirmText").textContent=message;$("accountConfirmOK").textContent=action;accountConfirm.dataset.danger=String(danger);return new Promise(resolve=>{confirmResolve=resolve;accountConfirm.showModal();$("accountConfirmCancel").focus({preventScroll:true})})}
 $("accountConfirmCancel").onclick=()=>finishConfirmation(false);
 $("accountConfirmOK").onclick=()=>finishConfirmation(true);
 accountConfirm.addEventListener("cancel",e=>{e.preventDefault();finishConfirmation(false)});
 accountConfirm.addEventListener("close",()=>{if(confirmResolve&&!accountConfirm.open){const resolve=confirmResolve;confirmResolve=null;resolve(false)}});
 accountConfirm.addEventListener("click",e=>{if(e.target===accountConfirm){const r=accountConfirm.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)finishConfirmation(false)}});
 document.addEventListener("keydown",e=>{if(e.key==="Escape"&&accountConfirm.open){e.preventDefault();e.stopImmediatePropagation();finishConfirmation(false)}},true);
 function securityStatus(t){$("securityStatus").textContent=t}
 function disableSecurity(on){for(const id of ["securityCurrent","securityNew","securityConfirm","securityDeleteConfirm","securitySubmit","securityClose"])$(id).disabled=on}
 function closeSecurity(){if(working)return;$("accountSecurity").hidden=true;$("securityForm").reset();$("securityStatus").textContent="";$("welcomeScreen").inert=false;for(const id of ["drawer","homeHeader"])$(id).inert=false;document.querySelector("main").inert=false;if(deletionPending&&booted)location.reload()}
 function openSecurity(mode){
  if(!user||working||window.HentIsTouring?.()){status("Quitte le GPS et attends la fin de la sauvegarde.");return}
  securityMode=mode;const del=mode==="delete",googleOnly=del&&hasProvider(user,"google.com")&&!hasProvider(user,"password");$("accountSecurity").dataset.mode=mode;$("securityTitle").textContent=del?"Supprimer mon compte":"Modifier mon mot de passe";
  $("securityDescription").textContent=del?"Cette action supprime tes données enregistrées en ligne et les données de ce compte sur cet appareil. Si la connexion est interrompue, la suppression pourra être reprise en te reconnectant." :"Confirme ton mot de passe actuel et choisis un nouveau mot de passe d’au moins 8 caractères.";if(googleOnly)$("securityDescription").textContent+=" Confirme ton identité avec Google pour continuer.";
  $("securityForm").reset();$("securityPasswordWrap").hidden=googleOnly;$("securityCurrent").required=!googleOnly;$("securityNew").required=$("securityConfirm").required=!del;$("securityDeleteConfirm").required=del;
  $("securityChangeFields").hidden=del;$("securityDeleteFields").hidden=!del;$("securitySubmit").textContent=del?(googleOnly?"Confirmer avec Google":"Supprimer définitivement"):"Enregistrer le mot de passe";
  $("securityStatus").textContent="";$("accountSecurity").hidden=false;$("welcomeScreen").inert=true;for(const id of ["drawer","homeHeader"])$(id).inert=true;document.querySelector("main").inert=true;disableSecurity(false);(googleOnly?$("securityDeleteConfirm"):$("securityCurrent")).focus();
 }
 function deletionGate(message){syncState("blocked");$("syncTop").hidden=true;if(window.HentIsTouring?.())$("tourQuit").click();deletionPending=true;blocked=true;initial=false;document.body.classList.add("account-gated");$("welcomeScreen").hidden=false;gateMode("wait");status(message)}
 async function sendVerification(u,automatic=false){
  if(!u||u.emailVerified)return;
  if(Date.now()-verifySentAt<60000){if(!automatic)status("Un lien a déjà été envoyé. Attends une minute avant de le renvoyer.");return}
  $("verifyResend").disabled=true;
  try{await A.sendEmailVerification(u);verifySentAt=Date.now();status("Lien envoyé. Consulte ta boîte de réception et les indésirables, puis reviens ici.")}
  catch(e){status(issue(e))}finally{$("verifyResend").disabled=false}
 }
 function verifyGate(u){gateMode("verify");$("verifyEmail").textContent=u.email||"";status("Confirme ton adresse pour accéder à ton compte.");if(autoVerify){autoVerify=false;sendVerification(u,true)}}
 $("verifyResend").onclick=()=>sendVerification(user);
 $("verifyContinue").onclick=async()=>{if(!user||working)return;working=true;$("verifyContinue").disabled=true;try{const u=user;await A.reload(u);if(!u.emailVerified){status("Adresse pas encore confirmée. Ouvre le lien reçu par e-mail.");return}await A.getIdToken(u,true);working=false;await resolve(u)}catch(e){status(issue(e))}finally{working=false;$("verifyContinue").disabled=false}};
 $("securityClose").onclick=closeSecurity;document.addEventListener("keydown",e=>{if(e.key==="Escape"&&!$("accountSecurity").hidden){e.stopImmediatePropagation();closeSecurity()}},true);
 $("welcomeDelete").onclick=()=>openSecurity("delete");$("accountDelete").onclick=()=>openSecurity("delete");$("accountPasswordChange").onclick=()=>openSecurity("password");
 $("welcomeClearLocal").onclick=async()=>{if(user||!owner())return;const previousOwner=owner();if(await askAccount("Retirer les données de cet appareil ?","Les changements non synchronisés seront perdus. Les données enregistrées en ligne ne seront pas supprimées.","Retirer les données",true)&&!user&&owner()===previousOwner){clearAccount();location.reload()}};

 function showAuth(){gateMode("auth");busyAuth=false;syncBtns();status(sessionStorage.getItem("hm_deleted")==="1"?"Compte supprimé.":externalDelete?"Connecte-toi au compte que tu veux supprimer.":"Connecte-toi ou crée un compte.");sessionStorage.removeItem("hm_deleted")}
 function issue(e){const c=e?.code||"";return c.includes("native-no-account")?"Aucun compte Google disponible. Ajoute ou reconnecte ton compte Google sur Android.":c.includes("native-provider")?"Le service de connexion Google est indisponible sur ce téléphone. Vérifie les services Google Play.":c.includes("native-busy")?"Connexion Google déjà en cours.":c.includes("native-configuration")?"La connexion Google n’est pas encore correctement configurée. Tu peux te connecter par e-mail.":c.includes("native-unavailable")?(googleNative()?"Connexion Google Android indisponible. Vérifie l’enregistrement Android et le certificat SHA-1 dans Firebase.":"La connexion Google dans l’application nécessite le nouvel APK. Tu peux toujours utiliser ton adresse e-mail."):c.includes("native-timeout")?"Connexion Google expirée. Réessaie.":c.includes("popup-closed")||c.includes("cancelled-popup")||c.includes("native-cancel")?"Connexion Google annulée.":c.includes("popup-blocked")?"Autorise les fenêtres de connexion Google dans ton navigateur.":c.includes("unauthorized-domain")?"Domaine GitHub Pages à autoriser dans Firebase Authentication.":c.includes("account-exists-with-different-credential")||c.includes("credential-already-in-use")?"Un compte existe déjà. Connecte-toi au compte d’origine et associe Google dans Mon compte.":c.includes("user-mismatch")?"Choisis le compte Google lié à ce compte Hent Mat.":c.includes("invalid-credential")||c.includes("wrong-password")||c.includes("user-not-found")?"Adresse e-mail ou mot de passe incorrect.":c.includes("email-already-in-use")?"Cette adresse est déjà utilisée. Connecte-toi à ce compte.":c.includes("weak-password")?"Choisis un mot de passe d’au moins 8 caractères.":c.includes("invalid-email")?"Adresse e-mail invalide.":c.includes("too-many-requests")?"Trop de tentatives. Réessaie plus tard.":c.includes("network")||c.includes("unavailable")?"Connexion indisponible. Réessaie.":e?.message==="DELETE_PENDING"?"Suppression de compte en cours : les sauvegardes sont bloquées.":e?.message==="CONFLICT"?"Conflit entre appareils : aucune donnée écrasée.":e?.message==="STORAGE"?"Stockage local insuffisant. Les données d’origine sont conservées.":"Service de comptes indisponible. Vérifie la connexion et la configuration."}
 const stateRef=u=>F.doc(db,"users",u.uid,"state","current");
 const deletionRef=u=>F.doc(db,"users",u.uid,"meta","deletion");
 const tripRef=(u,id)=>F.doc(db,"users",u.uid,"trips",id);
 async function fetchRemote(u){const snap=await F.getDocFromServer(stateRef(u));if(!snap.exists())return null;const d=snap.data();if(!Array.isArray(d.historyRefs)||d.historyRefs.length>400||!d.data||!Number.isInteger(d.rev)||d.rev<1||d.historyRefs.some(id=>typeof id!=="string"))throw Error("Invalid account data");const history=await Promise.all(d.historyRefs.map(async id=>{const t=await F.getDocFromServer(tripRef(u,id));if(!t.exists())throw Error("Missing history");return t.data().trip}));return {rev:d.rev,data:d.data,history}}
 async function writeRemote(u,s,rev){
  if(auth.currentUser?.uid!==u.uid)throw Error("CONFLICT");
  const ids=await Promise.all(s.history.map(t=>hash(t)));
  await F.runTransaction(db,async tx=>{const lock=await tx.get(deletionRef(u));if(lock.exists())throw Error("DELETE_PENDING");const snap=await tx.get(stateRef(u)),remote=snap.exists()?snap.data():null;if((remote?.rev||0)!==rev)throw Error("CONFLICT");const previous=new Set(remote?.historyRefs||[]);for(let i=0;i<ids.length;i++)if(!previous.has(ids[i]))tx.set(tripRef(u,ids[i]),{trip:s.history[i]});tx.set(stateRef(u),{rev:rev+1,data:s.data,historyRefs:ids,onboarded:true,updatedAt:F.serverTimestamp()})});
  return rev+1;
 }
 async function sync(manual=false){
  if(get("mt_validation_pending")!==null){syncState("error");if(manual)status("Validation locale en attente. Redémarre Hent Mat.");return false}
  if(!user||working||!initial||blocked||!completeFor(user)||!user.emailVerified||deletionPending||accountConfirm.open||!$("accountSecurity").hidden||profileDialog.open)return false;
  if(!navigator.onLine){syncState("offline");if(manual)status("Hors connexion · les modifications restent sur cet appareil.");return false}
  working=true;
  try{
   const u=user,local=read(),fingerprint=await hash(local),base=get("mt_cloud_baseline"),rev=Number(get("mt_cloud_rev")||0);
   if(fingerprint===base){if(manual){actualSync=true;syncState("syncing");status("Synchronisation…");if((await F.getDocFromServer(deletionRef(u))).exists())throw Error("DELETE_PENDING");const remote=await fetchRemote(u);if(!remote)throw Error("CONFLICT");if(remote.rev!==rev){remoteAhead=true;if(window.HentIsTouring?.()){status("Nouvelle sauvegarde disponible. Quitte le GPS avant de restaurer.");syncState("remote");return false}if(await askAccount("Restaurer la sauvegarde ?","Les réglages et les tournées de ce téléphone seront remplacés par la dernière sauvegarde de ton compte.","Restaurer")){if(await hash(read())!==fingerprint){status("Les données locales ont changé. Relance la synchronisation.");syncState("pending");return false}await apply(remote,u);location.reload();return true}status("Restauration annulée.");syncState("remote");return false}remoteAhead=false;set("mt_cloud_sync_at",String(Date.now()));status("Sauvegarde à jour.")}
    syncState(remoteAhead?"remote":"ready");if(!remoteAhead){void statsAfterSync(u,local);setTimeout(()=>{void maybePromptStats(u)},0)}return true}
   actualSync=true;syncState("syncing");if(manual)status("Synchronisation…");
   const newRev=await writeRemote(u,local,rev);remember(u,newRev,fingerprint);const same=await hash(read())===fingerprint;syncState(same?"ready":"pending");status("Dernière sauvegarde : "+new Date().toLocaleTimeString("fr-FR",{hour:"2-digit",minute:"2-digit"}));if(same){void statsAfterSync(u,local);setTimeout(()=>{void maybePromptStats(u)},0)}return true;
  }catch(e){if(e.message==="CONFLICT")blocked=true;if(e.message==="DELETE_PENDING"){deletionGate("Suppression du compte en cours. Reconnecte-toi pour la terminer.");}else{syncState(blocked?"blocked":navigator.onLine?"error":"offline");status(issue(e))}return false}finally{working=false;actualSync=false}
 }
 // Configuration d'un nouveau compte : ne touche pas aux données locales avant confirmation.
 const defaults=()=>({color:"blue",pause:{time:"12:00",duration:0},start:"gps",end:"",voice:true,routeChoice:"fastest",flat:false,arrival:true,vibrate:false,awake:true,vehicle:"arrow",theme:"hent",zone:HentZone.normalize(null),processed:true,labels:"numbers"});
 const themes=[["auto","Automatique","#d8e7e1","#28695c"],["hent","Clair · Hent Mat","#e9f1eb","#238456"],["glacier","Glacier","#e5edf7","#245edb"],["midnight","Sombre · Midnight","#2a3848","#248457"],["sand","Sable","#f0e9dd","#8c5c37"],["contrast","Contraste Pro","#30383f","#ffcf24"]];
 for(const [id,name,bg,accent] of themes){const b=document.createElement("button");b.type="button";b.className="setup-theme";b.dataset.theme=id;const sw=document.createElement("span");sw.className="setup-swatch";sw.style.background=bg;const bar=document.createElement("b"),dot=document.createElement("i");bar.style.background=dot.style.background=accent;sw.append(bar,dot);b.append(sw,document.createTextNode(name));b.onclick=()=>chooseTheme(id);$("setupThemes").append(b)}
 const zoneUI=()=>{const qf=setupZone.enabled&&HentZone.isQf(setupZone);$("setupFrance").setAttribute("aria-pressed",String(!setupZone.enabled));$("setupQf").setAttribute("aria-pressed",String(qf));$("setupMap").setAttribute("aria-pressed",String(setupZone.enabled&&!qf));$("setupZoneSummary").textContent=HentZone.summary(setupZone)};
 $("setupFrance").onclick=()=>{setupZone=HentZone.normalize(null);zoneUI()};$("setupQf").onclick=()=>{setupZone=HentZone.normalize({enabled:true,codes:HentZone.QF_CODES});zoneUI()};
 $("setupMap").onclick=()=>{if(!setupPicker)setupPicker=HentZonePicker({get:()=>setupZone,save:z=>{setupZone=z;zoneUI()},open:()=>{document.body.classList.add("account-setup-zone");$("welcomeScreen").inert=true},close:()=>{document.body.classList.remove("account-setup-zone");$("welcomeScreen").inert=false;zoneUI()},summary:$("setupZoneSummary")});setupPicker.show()};
 function pointUI(){ $("setupStartWrap").hidden=$("setupStart").value!=="manual";$("setupEndWrap").hidden=$("setupEnd").value!=="addr" }
 $("setupStart").onchange=$("setupEnd").onchange=pointUI;
 for(const role of ["Start","End"]){const input=$("setup"+role+"Address"),results=$("setup"+role+"Results");let timer,seq=0;
  input.oninput=()=>{clearTimeout(timer);const n=++seq;delete points[role];results.replaceChildren();const q=input.value.trim();if(q.length<3)return;timer=setTimeout(async()=>{results.textContent="Recherche…";try{const r=await fetch("https://data.geopf.fr/geocodage/search?q="+encodeURIComponent(q)+"&limit=6");if(!r.ok)throw Error();const d=await r.json();if(n!==seq)return;results.replaceChildren();for(const f of d.features||[]){const c=f.geometry?.coordinates,label=f.properties?.label;if(!label||!c||!c.every(Number.isFinite))continue;const b=document.createElement("button");b.type="button";b.textContent=label;b.onclick=()=>{seq++;points[role]={name:label,point:{lat:c[1],lon:c[0]}};input.value=label;results.textContent="Adresse sélectionnée ✓"};results.append(b)}if(!results.children.length)results.textContent="Aucune adresse trouvée."}catch{if(n===seq)results.textContent="Recherche indisponible. Réessaie."}},350)}
 }
 function populate(useLocal){
  const d=useLocal?initialLocal.data:{},p={...defaults(),...parse(d.mt_prefs,{})};p.pause={...defaults().pause,...p.pause};
  $("setupFirstName").value=cleanName(parse(d.mt_profile,{}).firstName||user?.displayName?.trim().split(/\s+/)[0]||"");setupZone=HentZone.normalize(p.zone);zoneUI();$("setupSvc").value=d.mt_svc??"2";
  $("setupStart").value=p.start;$("setupEnd").value=p.end;$("setupPauseTime").value=p.pause.time;$("setupPauseDuration").value=p.pause.duration;$("setupColor").value=p.color;
  points={Start:parse(d.mt_saved_start,null),End:parse(d.mt_end,null)};
  for(const role of ["Start","End"]){$("setup"+role+"Address").value=points[role]?.name||"";$("setup"+role+"Results").replaceChildren()}
  for(const [id,k] of [["Voice","voice"],["Arrival","arrival"],["Vibrate","vibrate"],["Awake","awake"],["Processed","processed"]])$("setup"+id).checked=!!p[k];
  $("setupView").value=p.flat?"2d":"3d";setupVehicle=HentVehicleId(p.vehicle);HentVehiclePicker($("setupVehicle"),setupVehicle,id=>setupVehicle=id);$("setupLabels").value=p.labels;chooseTheme(themes.some(t=>t[0]===p.theme)?p.theme:"hent");pointUI()
 }
 $("setupImportLocal").onchange=()=>populate($("setupImportLocal").checked);
 const pages=["setupZone","setupTrip","setupNav","setupAppearance"],titles=["Ta zone de recherche","Tes tournées","Ton GPS","Ton apparence"];
 function step(n){setupStep=n;for(let i=0;i<4;i++)$(pages[i]).hidden=i!==n;$("setupTitle").textContent=titles[n];$("setupProgress").textContent="Étape "+(n+1)+" sur 4";$("setupProgressFill").style.width=(n+1)*25+"%";$("setupBack").hidden=n===0;$("setupNext").textContent=n===3?"Commencer ma tournée":"Continuer";$("setupMigration").hidden=n!==0||!initialLocal||!hasLocal(initialLocal)||!!owner();$("welcomeScreen").scrollTop=0;status("")}
 function onboarding(local){initialLocal=local;gateMode("setup");$("setupImportLocal").checked=false;populate(false);step(0)}
 function validateStep(){if(setupStep!==1)return true;for(const id of ["setupSvc","setupPauseDuration"]){const v=$(id).value;if(v===""||!$(id).checkValidity()){status("Indique une durée comprise entre 0 et 180 minutes.");$(id).focus();return false}}if($("setupStart").value==="manual"&&!points.Start?.point||$("setupEnd").value==="addr"&&!points.End?.point){status("Sélectionne une adresse dans les résultats, ou choisis un autre mode de départ/fin.");return false}return true}
 function configuration(){
  const p={color:$("setupColor").value,pause:{time:$("setupPauseTime").value||"12:00",duration:Number($("setupPauseDuration").value)},start:$("setupStart").value,end:$("setupEnd").value,voice:$("setupVoice").checked,flat:$("setupView").value==="2d",arrival:$("setupArrival").checked,vibrate:$("setupVibrate").checked,awake:$("setupAwake").checked,vehicle:setupVehicle,theme,zone:setupZone,processed:$("setupProcessed").checked,labels:$("setupLabels").value};
  const use=$("setupImportLocal").checked, s=use?JSON.parse(JSON.stringify(initialLocal)):{data:Object.fromEntries(keys.map(k=>[k,null])),history:[]};
  const active=use&&(parse(s.data.mt_stops,[]).length||parse(s.data.mt_log,[]).length||parse(s.data.mt_absents,[]).length);
  const firstName=cleanName($("setupFirstName").value),oldProfile=parse(s.data.mt_profile,{});if(firstName||photoOK(oldProfile.photo))s.data.mt_profile=JSON.stringify({firstName,photo:photoOK(oldProfile.photo)?oldProfile.photo:""});else s.data.mt_profile=null;
  Object.assign(s.data,{mt_prefs:JSON.stringify(p),mt_svc:$("setupSvc").value,mt_nav_mute:p.voice?"0":"1",mt_nav_flat:p.flat?"1":"0",mt_saved_start:points.Start?JSON.stringify(points.Start):null});
  if(!active){s.data.mt_start=p.start==="manual"?JSON.stringify(points.Start):null;s.data.mt_start_mode=p.start;s.data.mt_end=p.end==="addr"?JSON.stringify(points.End):null;s.data.mt_endmode=p.end}
  else if(p.end==="addr")s.data.mt_end=JSON.stringify(points.End);
  return s
 }
 $("setupBack").onclick=()=>{if(!working&&setupStep>0)step(setupStep-1)};
 $("setupNext").onclick=async()=>{if(working||!validateStep())return;if(setupStep<3){step(setupStep+1);return}working=true;$("setupNext").disabled=true;$("setupBack").disabled=true;$("welcomeSignOut").disabled=true;status("Enregistrement de tes réglages…");try{const u=user,s=configuration();if(!owner()&&!$("setupImportLocal").checked)preserveLocal(initialLocal);s.rev=await writeRemote(u,s,0);await apply(s,u);bootApp(u,"Compte configuré · réglages enregistrés.")}catch(e){status(issue(e));$("welcomeRetry").hidden=false}finally{working=false;$("setupNext").disabled=false;$("setupBack").disabled=false;$("welcomeSignOut").disabled=false}};
 async function resolve(u){
  if(signingOut)return;
  const epoch=++authEpoch;user=u;initial=false;blocked=false;restoring=null;authReady=true;busyAuth=false;syncBtns();
  if(!u){if(booted&&owner()){location.reload();return}showAuth();return}
  if(booted){location.reload();return}
  gateMode("wait");status("Récupération des réglages de ton compte…");
  if(externalDelete){status("Confirme la suppression de ton compte. Les autres comptes de cet appareil ne seront pas modifiés.");openSecurity("delete");return}
  if(!u.emailVerified){verifyGate(u);return}

  if(owner()&&owner()!==u.uid){status("Ce téléphone contient les données d’un autre compte. Reconnecte-toi à ce compte pour les sauvegarder et te déconnecter correctement.");return}
  if(window.HentRecoverValidation?.()===false){status("Une livraison attend sa récupération. Libère de l’espace puis réessaie ; les données sont conservées.");$("welcomeRetry").hidden=false;return}
  if(!navigator.onLine&&completeFor(u)){bootApp(u,"Hors connexion · données enregistrées sur ce téléphone.");return}
  const local=read();
  try{
   const lock=await F.getDocFromServer(deletionRef(u));if(epoch!==authEpoch)return;if(lock.exists()){deletionGate("La suppression de ce compte a déjà été demandée. Termine-la pour effacer les données restantes.");openSecurity("delete");return}const remote=await fetchRemote(u);if(epoch!==authEpoch)return;
   if(!remote){if(owner()===u.uid){status("La sauvegarde de ce compte est absente. Les données locales sont protégées ; vérifie le projet Firebase.");$("welcomeRetry").hidden=false;return}onboarding(local);return}
   const rev=Number(get("mt_cloud_rev")||0);
   if(owner()===u.uid&&rev===remote.rev){remember(u,rev,get("mt_cloud_baseline")||await hash(local));bootApp(u);return}
   if(owner()===u.uid&&await hash(local)!==get("mt_cloud_baseline")){blocked=true;bootApp(u,"Conflit entre appareils : données locales conservées, synchronisation bloquée.");blocked=true;return}
   const restore=async()=>{if(epoch!==authEpoch||working)return;working=true;try{if(!owner())preserveLocal(local);await apply(remote,u);bootApp(u,"Réglages et tournées restaurés.")}catch(e){status(issue(e));$("welcomeRetry").hidden=false}finally{working=false}};
   if(!owner()&&hasLocal(local)){restoring=restore;$("welcomeRestore").hidden=false;status("Une ancienne tournée ou des réglages sont présents sur ce téléphone. La restauration conservera une copie locale de sécurité.");return}
   await restore()
  }catch(e){if(epoch!==authEpoch)return;if(owner()===u.uid&&(completeFor(u)||get("mt_cloud_baseline"))&&(e.code?.includes("unavailable")||e.code?.includes("network")||!navigator.onLine)){remember(u,Number(get("mt_cloud_rev")||0),get("mt_cloud_baseline")||"",false);bootApp(u,"Hors connexion · données enregistrées sur ce téléphone.");return}status(issue(e));$("welcomeRetry").hidden=false}
 }
 $("welcomeRestore").onclick=()=>{if(restoring){$("welcomeRestore").disabled=true;restoring().finally(()=>{$("welcomeRestore").disabled=false})}};
 $("welcomeRetry").onclick=()=>{if(!working){if(user)resolve(user);else location.reload()}};
 $("welcomeSignOut").onclick=async()=>{if(working)return;setupPicker?.destroy();setupPicker=null;document.body.classList.remove("account-setup-zone");$("welcomeScreen").inert=false;await A.signOut(auth);location.reload()};
 window.HentHandleBack=()=>{if(profileDialog.open){closeProfile();return true}if(accountConfirm.open){finishConfirmation(false);return true}if(!$("accountSecurity").hidden){closeSecurity();return true}if(! $("zoneScreen").hidden){setupPicker?.dismiss();return true}if(!$("welcomeSetup").hidden){if(setupStep>0)step(setupStep-1);return true}return false};
 $("accountOpen").onclick=()=>location.reload();
 $("welcomeLocal").onclick=()=>{if(!validConfig&&!owner())bootApp(null,"Mode local de test · aucune donnée envoyée.")};
 if(!validConfig){$("welcomeLoading").hidden=true;$("welcomeClearLocal").hidden=!owner();status("Service de comptes non configuré. Les données existantes restent sur ce téléphone.");$("welcomeLocal").hidden=!!owner();syncBtns();return}
 try{const base="https://www.gstatic.com/firebasejs/10.14.1/";const [app,a,f]=await Promise.all([import(base+"firebase-app.js"),import(base+"firebase-auth.js"),import(base+"firebase-firestore.js")]);A=a;F=f;const instance=app.initializeApp(cfg);auth=A.getAuth(instance);auth.languageCode="fr";db=F.getFirestore(instance)}catch(e){$("welcomeLoading").hidden=true;status("Service de comptes indisponible. Vérifie ta connexion.");$("welcomeRetry").hidden=false;return}
 if(embedded&&!googleNative()){$("googleHint").hidden=false;$("googleHint").textContent="Google est disponible après la prochaine mise à jour Android. La connexion par e-mail reste disponible."}
 $("welcomeGoogle").onclick=async()=>{if(busyAuth||!authReady||user)return;busyAuth=true;authAction="google";autoVerify=false;syncBtns();setFeedback("googleFeedback","Connexion avec Google…","wait");try{await googleOperation("login")}catch(e){setFeedback("googleFeedback",issue(e));busyAuth=false;authAction="";syncBtns()}};
 $("accountGoogleLink").onclick=async()=>{if(!user||working||!initial||blocked)return;const u=user;working=true;$("accountGoogleLink").disabled=true;try{await googleOperation("link",u);await A.reload(u);updateProviders();status("Compte Google associé. Tu peux désormais te connecter avec Google.")}catch(e){status(issue(e))}finally{working=false;$("accountGoogleLink").disabled=false}};
 matchMedia("(prefers-color-scheme: dark)").addEventListener?.("change",()=>{if(!booted&&theme==="auto")chooseTheme(theme)});
 window.addEventListener("hent-system-theme",()=>{if(!booted&&theme==="auto")chooseTheme(theme)});
 A.onAuthStateChanged(auth,resolve,e=>{status(issue(e));$("welcomeRetry").hidden=false});
 $("welcomeForm").onsubmit=async e=>{e.preventDefault();if(busyAuth||!authReady)return;const input=$("welcomeEmail"),email=input.value.trim(),password=$("welcomePassword").value;if(externalDelete&&create)return;
  if(!email||!input.checkValidity()){setFeedback("authFeedback","Saisis une adresse e-mail valide.");input.setAttribute("aria-invalid","true");input.focus();return}
  if(!password||create&&password.length<8){setFeedback("authFeedback",create?"Choisis un mot de passe d’au moins 8 caractères.":"Saisis ton mot de passe.");$("welcomePassword").setAttribute("aria-invalid","true");$("welcomePassword").focus();return}
  if(create&&password!==$("welcomeConfirm").value){setFeedback("authFeedback","Les mots de passe ne correspondent pas.");$("welcomeConfirm").setAttribute("aria-invalid","true");return}
  busyAuth=true;authAction="login";autoVerify=create;syncBtns();setFeedback("authFeedback",create?"Création du compte…":"Connexion…","wait");try{await(create?A.createUserWithEmailAndPassword(auth,email,password):A.signInWithEmailAndPassword(auth,email,password));$("welcomePassword").value=$("welcomeConfirm").value=""}catch(e){autoVerify=false;setFeedback("authFeedback",issue(e));if(/invalid-credential|wrong-password|user-not-found|invalid-email/.test(e?.code||"")){input.setAttribute("aria-invalid","true");$("welcomePassword").setAttribute("aria-invalid","true")}busyAuth=false;authAction="";syncBtns()}};
 $("welcomeReset").onclick=async()=>{if(busyAuth||!authReady||Date.now()<resetUntil)return;const input=$("welcomeEmail");if(!input.checkValidity()||!input.value.trim()){setFeedback("resetFeedback","Saisis ton adresse e-mail valide pour réinitialiser ton mot de passe.");input.setAttribute("aria-invalid","true");input.focus();return}
  busyAuth=true;authAction="reset";syncBtns();setFeedback("resetFeedback","Envoi de la demande…","wait");
  const success=()=>{beginResetCooldown();setFeedback("resetFeedback","Si ce compte existe, un lien de réinitialisation a été envoyé. Consulte ta boîte de réception et les indésirables.","success")};
  try{await A.sendPasswordResetEmail(auth,input.value.trim());success()}catch(e){if(e?.code==="auth/user-not-found")success();else{if(e?.code==="auth/too-many-requests")beginResetCooldown();setFeedback("resetFeedback",issue(e))}}finally{busyAuth=false;authAction="";syncBtns()}};
 async function removeCloudCollection(u,name){
  // Read every document, including old history versions not referenced by
  // the current state. The rules forbid all new writes while locked.
  while(true){
   if(auth.currentUser?.uid!==u.uid)throw Error("CONFLICT");
   const q=F.query(F.collection(db,"users",u.uid,name),F.limit(15)),snap=await F.getDocsFromServer(q);
   if(snap.empty)return;
   const batch=F.writeBatch(db);snap.docs.forEach(d=>batch.delete(d.ref));await batch.commit();
  }
 }
 async function deleteAccount(u){
  const lock=deletionRef(u);
  await F.runTransaction(db,async tx=>{if(!(await tx.get(lock)).exists())tx.set(lock,{startedAt:F.serverTimestamp()})});
  deletionGate("Suppression du compte en cours…");$("welcomeScreen").inert=true;
  securityStatus("Suppression de l’historique, des favoris et des réglages…");
  await removeStats(u);localStorage.removeItem(statsCacheKey(u));localStorage.removeItem(statsOffKey(u));
  await removeCloudCollection(u,"trips");await removeCloudCollection(u,"state");
  securityStatus("Clôture du compte…");
  signingOut=true;
  try{await A.deleteUser(u)}catch(e){signingOut=false;throw e}
  if(owner()===u.uid){clearAccount();const other=parse(get("mt_v23_local_recovery"),[]).filter(x=>x.uid!==u.uid);if(other.length)set("mt_v23_local_recovery",JSON.stringify(other));else localStorage.removeItem("mt_v23_local_recovery")}
  sessionStorage.setItem("hm_deleted","1");location.replace("./index.html")
 }
 $("securityForm").onsubmit=async e=>{
  e.preventDefault();if(!user||working||window.HentIsTouring?.())return;
  const u=user,del=securityMode==="delete",password=$("securityCurrent").value,next=$("securityNew").value;
  if(del&&!$("securityDeleteConfirm").checked){securityStatus("Confirme que tu souhaites supprimer définitivement ce compte.");return}
  if(!del&&(next.length<8||next!==$("securityConfirm").value)){securityStatus("Les nouveaux mots de passe doivent correspondre et compter au moins 8 caractères.");return}
  if(!u.email){securityStatus("Ce compte ne possède pas d’adresse e-mail utilisable.");return}
  working=true;disableSecurity(true);securityStatus("Vérification de ton identité…");
  try{
   if(del&&hasProvider(u,"google.com")&&!hasProvider(u,"password"))await googleOperation("reauth",u);else await A.reauthenticateWithCredential(u,A.EmailAuthProvider.credential(u.email,password));
   if(del){await deleteAccount(u);return}
   await A.updatePassword(u,next);$("securityForm").reset();securityStatus("Mot de passe modifié avec succès. Tu peux fermer cet écran.")}
  catch(e){securityStatus(deletionPending?"Suppression interrompue. Tes données en ligne ne pourront plus être modifiées. Réessaie pour terminer. "+issue(e):issue(e))}
  finally{$("securityCurrent").value="";$("securityNew").value="";$("securityConfirm").value="";working=false;disableSecurity(false)}
 };
 $("accountSync").onclick=()=>{if(blocked){status("Synchronisation bloquée pour éviter un écrasement. Vérifie les sauvegardes des deux appareils.");return}sync(true)};
 $("accountLogout").onclick=async()=>{
  if(logoutPending)return;if(working||window.HentIsTouring?.()){status("Attends la fin de la sauvegarde et quitte le GPS.");return}
  logoutPending=true;$("accountLogout").disabled=true;
  const u=user;
  try{
   if(!await askAccount("Se déconnecter ?","Tes réglages et tes tournées seront sauvegardés avant de te déconnecter. Tu les retrouveras à ta prochaine connexion.","Se déconnecter"))return;
   if(auth.currentUser?.uid!==u?.uid||blocked||!await sync(true)||await hash(read())!==get("mt_cloud_baseline")){status("Sauvegarde non terminée. Les données restent sur ce téléphone.");return}
   signingOut=true;await A.signOut(auth);clearAccount();location.reload()
  }catch(e){signingOut=false;status(issue(e))}finally{logoutPending=false;$("accountLogout").disabled=false}
 };
 async function checkDeletion(){if(!booted||!user||working||deletionPending||!navigator.onLine)return;try{if((await F.getDocFromServer(deletionRef(user))).exists()){deletionGate("Suppression du compte en cours. Termine-la pour effacer les données restantes.")}}catch{}}
 setInterval(()=>{if(!document.hidden)checkDeletion()},60000);
 setInterval(()=>{if(!document.hidden)inspectSync()},3000);
 setInterval(()=>{if(!document.hidden)sync()},15000);window.addEventListener("online",()=>sync());document.addEventListener("visibilitychange",()=>{if(!document.hidden){checkDeletion();sync()}});
})();
