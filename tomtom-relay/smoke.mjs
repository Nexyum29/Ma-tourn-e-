import {upstream} from "./worker.mjs";
const key=process.env.TOMTOM_API_KEY;
if(!key){console.error("Secret TomTom indisponible");process.exit(1)}
const checks=[
 ["route", {points:[[48.577,-3.827],[48.668,-3.985]]}, j=>Array.isArray(j.routes)&&j.routes.some(r=>r.summary?.travelTimeInSeconds>0&&r.legs?.[0]?.points?.length>1&&r.guidance?.instructions?.length>0)],
 ["search", {query:"Tabac de la Madeleine Morlaix",center:[48.577,-3.827]}, j=>Array.isArray(j.results)&&j.results.some(r=>r.poi?.name&&Number.isFinite(r.position?.lat)&&Number.isFinite(r.position?.lon))]
];
let failed=false;
for(const [kind,body,validate] of checks){
  try{const response=await fetch(upstream(kind,body,key),{signal:AbortSignal.timeout(10000),redirect:"error"});
    if(!response.ok){console.error(kind+" HTTP "+response.status);failed=true;continue;}
    const valid=validate(await response.json());console.log(kind+" contrat: "+(valid?"OK":"INVALIDE"));if(!valid)failed=true;
  }catch{console.error(kind+" indisponible");failed=true;}
}
try {const r=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com",{signal:AbortSignal.timeout(10000),redirect:"error"});const data=await r.json();const ok=r.ok&&data.keys?.some(k=>k.kty==="RSA"&&k.kid);console.log("Clés publiques Firebase: "+(ok?"OK":"INVALIDE"));if(!ok)failed=true;}catch{console.error("Clés publiques indisponibles");failed=true;}
if(failed)process.exit(1);
