const account=process.env.CLOUDFLARE_ACCOUNT_ID,token=process.env.CLOUDFLARE_API_TOKEN;
async function request(url,params={}) {
  const r=await fetch(url,{redirect:"error",signal:AbortSignal.timeout(10000),...params});
  return r;
}
try{
  const r=await request("https://api.cloudflare.com/client/v4/accounts/"+account+"/workers/subdomain",{headers:{Authorization:"Bearer "+token}});
  if(!r.ok)throw Error("subdomain "+r.status);
  const j=await r.json(); const sub=j.result?.subdomain;
  if(!j.success||typeof sub!=="string"||!/^[-a-z0-9]+$/.test(sub))throw Error("missing subdomain");
  const base="https://hent-mat-tomtom."+sub+".workers.dev";
  let ready=false,last="not ready";
  for(let i=0;i<8;i++){
    try {
      const h=await request(base+"/health");
      if(h.ok&&(await h.json()).ready){ready=true;break;}
      last="health HTTP "+h.status;
    } catch(e){last=String(e.cause?.code||e.message).slice(0,80);}
    if(i<7)await new Promise(r=>setTimeout(r,15000));
  }
  if(!ready)throw Error("health not ready ("+last+")");
  const deny=await request(base+"/v1/route",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({points:[[48.57,-3.85],[48.60,-3.82]]})});
  if(deny.status!==401)throw Error("anonymous access not rejected");
  console.log("RELAY_READY "+base);
  console.log("UNAUTHENTICATED_REQUEST_REJECTED 401");
}catch(e){console.error("Relay verification failed: "+String(e.message).slice(0,100));process.exit(1);}
