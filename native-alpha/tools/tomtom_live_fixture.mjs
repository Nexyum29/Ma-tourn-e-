// Test-only: fetch genuine responses for public regional pairs, never customer data.
import {mkdir,writeFile} from "node:fs/promises";
import {upstream} from "../../tomtom-relay/worker.mjs";
const key=process.env.TOMTOM_API_KEY;
if(!key)throw Error("Test provider credentials unavailable");
const pairs=[
 [[48.65,-3.63],[48.57,-3.86]],
 [[48.50,-3.87],[48.57,-3.86]],
 [[48.849319,2.337306],[48.852891,2.367776]]
];
const fixtures=[];
for(const points of pairs){
 let response;
 try{response=await fetch(upstream("route",{points},key),{signal:AbortSignal.timeout(15000),redirect:"error"});}
 catch{throw Error("Live routing test network unavailable");}
 if(!response.ok)throw Error("Live routing contract HTTP "+response.status);
 const data=await response.json();
 if(!Array.isArray(data.routes)||data.routes.length===0)throw Error("Missing live route");
 console.log("Public route "+(fixtures.length+1)+": "+data.routes.map(r=>Math.round(r.summary.lengthInMeters/100)/10+" km / "+Math.round(r.summary.travelTimeInSeconds/60)+" min").join(", "));
 fixtures.push({points,data});
}
const dir="native-alpha/app/src/androidTest/assets";
await mkdir(dir,{recursive:true});
await writeFile(dir+"/tomtom-live-route-contract.json",JSON.stringify(fixtures));
