/* Hent Mat V23 – compte individuel, démarrage protégé et configuration initiale. */
(async()=>{
 'use strict';
 const $=id=>document.getElementById(id),cfg=window.HENT_FIREBASE_CONFIG;
 const keys=["mt_stops","mt_absents","mt_log","mt_done","mt_start","mt_saved_start","mt_end","mt_endmode","mt_start_mode","mt_origin","mt_planend","mt_svc","mt_prefs","mt_nav_mute","mt_nav_flat","mt_last","mt_legacy_recovery","mt_favorites","mt_profiles"];
 const read=()=>({data:Object.fromEntries(keys.filter(k=>!["mt_favorites","mt_profiles"].includes(k)||localStorage.getItem(k)!==null).map(k=>[k,localStorage.getItem(k)])),history:parse(localStorage.getItem("mt_history"),[])});
 const parse=(s,f)=>{try{return JSON.parse(s)||f}catch{return f}};
 const hash=async o=>Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(JSON.stringify(o))))).map(b=>b.toString(16).padStart(2,"0")).join("");
 const get=k=>localStorage.getItem(k),set=(k,v)=>localStorage.setItem(k,v);
 const status=t=>{$("welcomeStatus").textContent=t;$("accountStatus").textContent=t};
 const owner=()=>get("mt_cloud_owner");
 const completeFor=u=>owner()===u.uid&&get("mt_cloud_ready")===u.uid;
 const remember=(u,rev,baseline)=>{set("mt_cloud_owner",u.uid);set("mt_cloud_email",u.email||"");set("mt_cloud_rev",String(rev));set("mt_cloud_baseline",baseline);set("mt_cloud_ready",u.uid)};
 const apply=async(s,u)=>{
  if(auth.currentUser?.uid!==u.uid)throw Error("CONFLICT");
  const all=[...keys,"mt_history","mt_tour","mt_active","mt_cloud_owner","mt_cloud_email","mt_cloud_rev","mt_cloud_baseline","mt_cloud_ready"], before=all.map(k=>[k,get(k)]);
  try{for(const k of keys){const v=s.data[k];if(typeof v==="string")set(k,v);else localStorage.removeItem(k)}set("mt_history",JSON.stringify(s.history));localStorage.removeItem("mt_tour");set("mt_active",Date.now());remember(u,s.rev,await hash(read()))}
  catch(e){for(const k of all)localStorage.removeItem(k);for(const [k,v] of before)if(v!==null)set(k,v);throw e}
 };
 const hasLocal=s=>s.history.length>0||keys.some(k=>{const x=s.data[k];return x!==null&&x!==undefined&&!["[]","null","0",""].includes(x)});
 function preserveLocal(s){if(!hasLocal(s))return;const old=parse(get("mt_v23_local_recovery"),[]);old.push({at:Date.now(),snapshot:s});set("mt_v23_local_recovery",JSON.stringify(old))}
 const clearAccount=()=>{for(const k of [...keys,"mt_history","mt_tour","mt_active","mt_cloud_owner","mt_cloud_email","mt_cloud_rev","mt_cloud_baseline","mt_cloud_ready"])localStorage.removeItem(k)};
 const validConfig=!!(cfg?.apiKey&&cfg?.projectId&&cfg?.authDomain&&cfg?.appId);
 const externalDelete=new URLSearchParams(location.search).get("account")==="delete";
 let auth,db,A,F,user=null,initial=false,working=false,blocked=false,booted=false,authReady=false,create=false,setupStep=0,setupPicker=null,setupZone=HentZone.normalize(null),theme="hent",initialLocal=null,points={},busyAuth=false,restoring=null,authEpoch=0,signingOut=false,autoVerify=false,verifySentAt=0,securityMode="",deletionPending=false;
 if(externalDelete){$("welcomeTitle").textContent="Supprimer ton compte Hent Mat";$("welcomeAuth").querySelector(".welcome-copy").textContent="Connecte-toi au compte à supprimer. Aucun nouveau compte ne sera créé."; $("welcomeCreateTab").hidden=true;}

 const chooseTheme=t=>{theme=t;document.body.dataset.theme=t;document.body.classList.toggle("pref-dark",["midnight","contrast"].includes(t));for(const b of $("setupThemes").children)b.setAttribute("aria-pressed",String(b.dataset.theme===t))};
 const syncBtns=()=>{for(const id of ["welcomeSubmit","welcomeReset"])$(id).disabled=!validConfig||!authReady||busyAuth;for(const id of ["welcomeLoginTab","welcomeCreateTab","welcomeEmail","welcomePassword","welcomeConfirm"])$(id).disabled=busyAuth};
 const tab=(v)=>{create=v;$("welcomeLoginTab").setAttribute("aria-pressed",String(!v));$("welcomeCreateTab").setAttribute("aria-pressed",String(v));$("welcomeConfirmWrap").hidden=!v;$("welcomeConfirm").required=v;$("welcomePassword").autocomplete=v?"new-password":"current-password";$("welcomePassword").minLength=v?8:0;$("welcomeSubmit").textContent=v?"Créer mon compte":"Se connecter";$("welcomeReset").hidden=v;$("welcomeConfirm").value=""};
 $("welcomeLoginTab").onclick=()=>tab(false);$("welcomeCreateTab").onclick=()=>tab(true);
 function bootApp(u=null,message=""){
  if(booted)return;
  $("accountVerified").textContent=u?"Adresse e-mail vérifiée ✓":"";
  setupPicker?.destroy();setupPicker=null;document.body.classList.remove("account-gated","account-setup-zone");$("welcomeScreen").hidden=true;
  $("accountForm").hidden=!!u;$("accountConnected").hidden=!u;booted=true;initial=!!u;
  window.HentBoot();status(message||(u?"Compte connecté · "+u.email:"Mode local · aucune donnée envoyée."));
 }
 function gateMode(mode){$("welcomeAuth").hidden=mode!=="auth";$("welcomeSetup").hidden=mode!=="setup";$("welcomeVerify").hidden=mode!=="verify";$("welcomeRetry").hidden=true;$("welcomeRestore").hidden=true;$("welcomeSignOut").hidden=!user;$("welcomeDelete").hidden=!user;$("welcomeClearLocal").hidden=!!user||!owner();$("welcomeLocal").hidden=true}
 function securityStatus(t){$("securityStatus").textContent=t}
 function disableSecurity(on){for(const id of ["securityCurrent","securityNew","securityConfirm","securityDeleteConfirm","securitySubmit","securityClose"])$(id).disabled=on}
 function closeSecurity(){if(working)return;$("accountSecurity").hidden=true;$("securityForm").reset();$("securityStatus").textContent="";$("welcomeScreen").inert=false;for(const id of ["drawer","homeHeader"])$(id).inert=false;document.querySelector("main").inert=false;if(deletionPending&&booted)location.reload()}
 function openSecurity(mode){
  if(!user||working||window.HentIsTouring?.()){status("Quitte le GPS et attends la fin de la sauvegarde.");return}
  securityMode=mode;const del=mode==="delete";$("accountSecurity").dataset.mode=mode;$("securityTitle").textContent=del?"Supprimer mon compte":"Modifier mon mot de passe";
  $("securityDescription").textContent=del?"Cette action supprime tes données enregistrées en ligne et les données de ce compte sur cet appareil. Si la connexion est interrompue, la suppression pourra être reprise en te reconnectant.":"Confirme ton mot de passe actuel et choisis un nouveau mot de passe d’au moins 8 caractères.";
  $("securityForm").reset();$("securityCurrent").required=true;$("securityNew").required=$("securityConfirm").required=!del;$("securityDeleteConfirm").required=del;
  $("securityChangeFields").hidden=del;$("securityDeleteFields").hidden=!del;$("securitySubmit").textContent=del?"Supprimer définitivement":"Enregistrer le mot de passe";
  $("securityStatus").textContent="";$("accountSecurity").hidden=false;$("welcomeScreen").inert=true;for(const id of ["drawer","homeHeader"])$(id).inert=true;document.querySelector("main").inert=true;disableSecurity(false);$("securityCurrent").focus();
 }
 function deletionGate(message){if(window.HentIsTouring?.())$("tourQuit").click();deletionPending=true;blocked=true;initial=false;document.body.classList.add("account-gated");$("welcomeScreen").hidden=false;gateMode("wait");status(message)}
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
 $("welcomeClearLocal").onclick=()=>{if(user||!owner())return;if(confirm("Retirer les données locales de ce compte ? Les changements non synchronisés seront perdus. Les données en ligne ne sont pas supprimées.")){clearAccount();location.reload()}};

 function showAuth(){gateMode("auth");busyAuth=false;syncBtns();status(sessionStorage.getItem("hm_deleted")==="1"?"Compte supprimé.":externalDelete?"Connecte-toi au compte que tu veux supprimer.":"Connecte-toi ou crée un compte.");sessionStorage.removeItem("hm_deleted")}
 function issue(e){const c=e?.code||"";return c.includes("invalid-credential")||c.includes("wrong-password")||c.includes("user-not-found")?"Adresse e-mail ou mot de passe incorrect.":c.includes("email-already-in-use")?"Cette adresse est déjà utilisée. Connecte-toi à ce compte.":c.includes("weak-password")?"Choisis un mot de passe d’au moins 8 caractères.":c.includes("invalid-email")?"Adresse e-mail invalide.":c.includes("too-many-requests")?"Trop de tentatives. Réessaie plus tard.":c.includes("network")||c.includes("unavailable")?"Connexion indisponible. Réessaie.":e?.message==="DELETE_PENDING"?"Suppression de compte en cours : les sauvegardes sont bloquées.":e?.message==="CONFLICT"?"Conflit entre appareils : aucune donnée écrasée.":e?.message==="STORAGE"?"Stockage local insuffisant. Les données d’origine sont conservées.":"Service de comptes indisponible. Vérifie la connexion et la configuration."}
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
  if(!user||working||!initial||blocked||!completeFor(user)||!user.emailVerified||deletionPending||!$("accountSecurity").hidden)return false;
  working=true;if(manual)status("Synchronisation…");
  try{
   const u=user,local=read(),fingerprint=await hash(local),base=get("mt_cloud_baseline"),rev=Number(get("mt_cloud_rev")||0);
   if(fingerprint===base){if(manual){if((await F.getDocFromServer(deletionRef(u))).exists())throw Error("DELETE_PENDING");const remote=await fetchRemote(u);if(remote&&remote.rev!==rev){if(window.HentIsTouring?.()){status("Nouvelle sauvegarde disponible. Quitte le GPS avant de restaurer.");return false}if(confirm("Récupérer la dernière sauvegarde de ce compte ?")){await apply(remote,u);location.reload();return true}return false}status("Sauvegarde à jour.")}return true}
   const newRev=await writeRemote(u,local,rev);remember(u,newRev,fingerprint);status("Dernière sauvegarde : "+new Date().toLocaleTimeString("fr-FR",{hour:"2-digit",minute:"2-digit"}));return true;
  }catch(e){if(e.message==="CONFLICT")blocked=true;if(e.message==="DELETE_PENDING"){deletionGate("Suppression du compte en cours. Reconnecte-toi pour la terminer.");}else status(issue(e));return false}finally{working=false}
 }
 // Configuration d'un nouveau compte : ne touche pas aux données locales avant confirmation.
 const defaults=()=>({color:"blue",pause:{time:"12:00",duration:0},start:"gps",end:"",voice:true,flat:false,arrival:true,vibrate:false,awake:true,theme:"hent",zone:HentZone.normalize(null),processed:true,labels:"numbers"});
 const themes=[["hent","Hent Mat","#e9f1eb","#238456"],["glacier","Glacier","#e5edf7","#245edb"],["midnight","Midnight","#2a3848","#248457"],["sand","Sable","#f0e9dd","#8c5c37"],["contrast","Contraste Pro","#30383f","#ffcf24"]];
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
  setupZone=HentZone.normalize(p.zone);zoneUI();$("setupSvc").value=d.mt_svc??"2";
  $("setupStart").value=p.start;$("setupEnd").value=p.end;$("setupPauseTime").value=p.pause.time;$("setupPauseDuration").value=p.pause.duration;$("setupColor").value=p.color;
  points={Start:parse(d.mt_saved_start,null),End:parse(d.mt_end,null)};
  for(const role of ["Start","End"]){$("setup"+role+"Address").value=points[role]?.name||"";$("setup"+role+"Results").replaceChildren()}
  for(const [id,k] of [["Voice","voice"],["Arrival","arrival"],["Vibrate","vibrate"],["Awake","awake"],["Processed","processed"]])$("setup"+id).checked=!!p[k];
  $("setupView").value=p.flat?"2d":"3d";$("setupLabels").value=p.labels;chooseTheme(themes.some(t=>t[0]===p.theme)?p.theme:"hent");pointUI()
 }
 $("setupImportLocal").onchange=()=>populate($("setupImportLocal").checked);
 const pages=["setupZone","setupTrip","setupNav","setupAppearance"],titles=["Ta zone de recherche","Tes tournées","Ton GPS","Ton apparence"];
 function step(n){setupStep=n;for(let i=0;i<4;i++)$(pages[i]).hidden=i!==n;$("setupTitle").textContent=titles[n];$("setupProgress").textContent="Étape "+(n+1)+" sur 4";$("setupProgressFill").style.width=(n+1)*25+"%";$("setupBack").hidden=n===0;$("setupNext").textContent=n===3?"Commencer ma tournée":"Continuer";$("setupMigration").hidden=n!==0||!initialLocal||!hasLocal(initialLocal)||!!owner();$("welcomeScreen").scrollTop=0;status("")}
 function onboarding(local){initialLocal=local;gateMode("setup");$("setupImportLocal").checked=false;populate(false);step(0)}
 function validateStep(){if(setupStep!==1)return true;for(const id of ["setupSvc","setupPauseDuration"]){const v=$(id).value;if(v===""||!$(id).checkValidity()){status("Indique une durée comprise entre 0 et 180 minutes.");$(id).focus();return false}}if($("setupStart").value==="manual"&&!points.Start?.point||$("setupEnd").value==="addr"&&!points.End?.point){status("Sélectionne une adresse dans les résultats, ou choisis un autre mode de départ/fin.");return false}return true}
 function configuration(){
  const p={color:$("setupColor").value,pause:{time:$("setupPauseTime").value||"12:00",duration:Number($("setupPauseDuration").value)},start:$("setupStart").value,end:$("setupEnd").value,voice:$("setupVoice").checked,flat:$("setupView").value==="2d",arrival:$("setupArrival").checked,vibrate:$("setupVibrate").checked,awake:$("setupAwake").checked,theme,zone:setupZone,processed:$("setupProcessed").checked,labels:$("setupLabels").value};
  const use=$("setupImportLocal").checked, s=use?JSON.parse(JSON.stringify(initialLocal)):{data:Object.fromEntries(keys.map(k=>[k,null])),history:[]};
  const active=use&&(parse(s.data.mt_stops,[]).length||parse(s.data.mt_log,[]).length||parse(s.data.mt_absents,[]).length);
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
  }catch(e){if(epoch!==authEpoch)return;if(owner()===u.uid&&(completeFor(u)||get("mt_cloud_baseline"))&&(e.code?.includes("unavailable")||e.code?.includes("network")||!navigator.onLine)){remember(u,Number(get("mt_cloud_rev")||0),get("mt_cloud_baseline")||"");bootApp(u,"Hors connexion · données enregistrées sur ce téléphone.");return}status(issue(e));$("welcomeRetry").hidden=false}
 }
 $("welcomeRestore").onclick=()=>{if(restoring){$("welcomeRestore").disabled=true;restoring().finally(()=>{$("welcomeRestore").disabled=false})}};
 $("welcomeRetry").onclick=()=>{if(!working){if(user)resolve(user);else location.reload()}};
 $("welcomeSignOut").onclick=async()=>{if(working)return;setupPicker?.destroy();setupPicker=null;document.body.classList.remove("account-setup-zone");$("welcomeScreen").inert=false;await A.signOut(auth);location.reload()};
 window.HentHandleBack=()=>{if(!$("accountSecurity").hidden){closeSecurity();return true}if(! $("zoneScreen").hidden){setupPicker?.dismiss();return true}if(!$("welcomeSetup").hidden){if(setupStep>0)step(setupStep-1);return true}return false};
 $("accountOpen").onclick=()=>location.reload();
 $("welcomeLocal").onclick=()=>{if(!validConfig&&!owner())bootApp(null,"Mode local de test · aucune donnée envoyée.")};
 if(!validConfig){$("welcomeClearLocal").hidden=!owner();status("Service de comptes non configuré. Les données existantes restent sur ce téléphone.");$("welcomeLocal").hidden=!!owner();syncBtns();return}
 try{const base="https://www.gstatic.com/firebasejs/10.14.1/";const [app,a,f]=await Promise.all([import(base+"firebase-app.js"),import(base+"firebase-auth.js"),import(base+"firebase-firestore.js")]);A=a;F=f;const instance=app.initializeApp(cfg);auth=A.getAuth(instance);auth.languageCode="fr";db=F.getFirestore(instance)}catch(e){status("Service de comptes indisponible. Vérifie ta connexion.");$("welcomeRetry").hidden=false;return}
 A.onAuthStateChanged(auth,resolve,e=>{status(issue(e));$("welcomeRetry").hidden=false});
 $("welcomeForm").onsubmit=async e=>{e.preventDefault();if(busyAuth||!authReady)return;const email=$("welcomeEmail").value.trim(),password=$("welcomePassword").value;if(externalDelete&&create)return;if(create&&password!==$("welcomeConfirm").value){status("Les mots de passe ne correspondent pas.");return}busyAuth=true;autoVerify=create;syncBtns();status(create?"Création du compte…":"Connexion…");try{await(create?A.createUserWithEmailAndPassword(auth,email,password):A.signInWithEmailAndPassword(auth,email,password));$("welcomePassword").value=$("welcomeConfirm").value=""}catch(e){autoVerify=false;status(issue(e));busyAuth=false;syncBtns()}};
 $("welcomeReset").onclick=async()=>{const input=$("welcomeEmail");if(!input.checkValidity()||!input.value.trim()){status("Saisis ton adresse e-mail.");input.focus();return}try{await A.sendPasswordResetEmail(auth,input.value.trim());status("Si ce compte existe, un lien de réinitialisation a été envoyé.")}catch(e){status(issue(e))}};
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
   await A.reauthenticateWithCredential(u,A.EmailAuthProvider.credential(u.email,password));
   if(del){await deleteAccount(u);return}
   await A.updatePassword(u,next);$("securityForm").reset();securityStatus("Mot de passe modifié avec succès. Tu peux fermer cet écran.")}
  catch(e){securityStatus(deletionPending?"Suppression interrompue. Tes données en ligne ne pourront plus être modifiées. Réessaie pour terminer. "+issue(e):issue(e))}
  finally{$("securityCurrent").value="";$("securityNew").value="";$("securityConfirm").value="";working=false;disableSecurity(false)}
 };
 $("accountSync").onclick=()=>{if(blocked){status("Synchronisation bloquée pour éviter un écrasement. Vérifie les sauvegardes des deux appareils.");return}sync(true)};
 $("accountLogout").onclick=async()=>{if(working||window.HentIsTouring?.()){status("Attends la fin de la sauvegarde et quitte le GPS.");return}if(blocked||!await sync(true)||await hash(read())!==get("mt_cloud_baseline")){status("Sauvegarde non terminée. Les données restent sur ce téléphone.");return}if(!confirm("Se déconnecter de ce compte ? Les données sauvegardées resteront disponibles après reconnexion."))return;try{signingOut=true;await A.signOut(auth);clearAccount();location.reload()}catch(e){signingOut=false;status(issue(e))}};
 async function checkDeletion(){if(!booted||!user||working||deletionPending||!navigator.onLine)return;try{if((await F.getDocFromServer(deletionRef(user))).exists()){deletionGate("Suppression du compte en cours. Termine-la pour effacer les données restantes.")}}catch{}}
 setInterval(()=>{if(!document.hidden)checkDeletion()},60000);
 setInterval(()=>{if(!document.hidden)sync()},15000);window.addEventListener("online",()=>sync());document.addEventListener("visibilitychange",()=>{if(!document.hidden){checkDeletion();sync()}});
})();
