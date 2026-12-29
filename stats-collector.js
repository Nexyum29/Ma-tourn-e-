/* Hent Mat – statistiques facultatives, uniquement compteurs et jour local. */
(function(root){
 'use strict';
 const VERSION='28.3',COLLECTION='hmStatsEvents';
 const day=t=>new Intl.DateTimeFormat('sv-SE',{timeZone:'Europe/Paris',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date(t));
 const validTime=x=>typeof x==='string'&&/^[0-9]{13}$/.test(x)&&Number(x)>0&&Number(x)<=Date.now()+60000;
 const eligible=x=>validTime(x);
 const idOK=x=>typeof x==='string'&&/^[A-Za-z0-9_-]{8,100}$/.test(x);
 const count=(arr)=>Array.isArray(arr)?arr.length:0;
 const parcels=arr=>Array.isArray(arr)?arr.reduce((s,x)=>{const n=Number(x?.parcels);return s+(Number.isInteger(n)&&n>=1&&n<=10000?n:1)},0):0;
 function records(uid,consent,history,now=Date.now()){
  if(!idOK(uid)||!eligible(consent)||!Number.isFinite(now))return [];
  const dayId=day(now),result=[{id:uid+'_day_'+dayId,data:{uid,kind:'day',eventId:dayId,day:dayId,version:VERSION,tours:0,delivered:0,absent:0,parcels:0}}],seen=new Set();
  for(const trip of Array.isArray(history)?history:[]){
   const date=Number(trip?.closedAt);
   if(!idOK(trip?.id)||!Number.isFinite(date)||date<Number(consent)||date>now+60000||seen.has(trip.id))continue;
   const delivered=count(trip.stops),absent=count(trip.absents),n=parcels(trip.stops);
   if(delivered+absent===0||delivered+absent>10000||n>100000)continue;
   seen.add(trip.id);
   result.push({id:uid+'_trip_'+trip.id,data:{uid,kind:'trip',eventId:trip.id,day:day(date),version:VERSION,tours:1,delivered,absent,parcels:n}});
  }
  return result;
 }
 const api={VERSION,COLLECTION,eligible,day,records};
 if(typeof module!=='undefined'&&module.exports)module.exports=api;else root.HentStatsCollector=api;
})(typeof globalThis!=='undefined'?globalThis:window);
