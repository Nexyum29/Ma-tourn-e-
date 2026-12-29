/* Hent Mat – calcul et suivi du guidage, sans dépendance de carte. */
(function(root){
  'use strict';
  const rad=Math.PI/180,R=6371000;
  function dist(a,b){const x=(b[0]-a[0])*rad*Math.cos((a[1]+b[1])*rad/2),y=(b[1]-a[1])*rad;return R*Math.hypot(x,y)}
  function bearing(a,b){const y=Math.sin((b[0]-a[0])*rad)*Math.cos(b[1]*rad);const x=Math.cos(a[1]*rad)*Math.sin(b[1]*rad)-Math.sin(a[1]*rad)*Math.cos(b[1]*rad)*Math.cos((b[0]-a[0])*rad);return (Math.atan2(y,x)/rad+360)%360}
  function format(m){m=Math.max(0,m);return m>=1000?(m/1000).toFixed(1).replace('.',',')+' km':Math.round(m/10)*10+' m'}
  function instruction(s){
    const m=s.maneuver||{},t=m.type||'',d=m.modifier||'',road=s.name||s.ref||'';
    if(t==='arrive')return {title:'Arrivée à destination',road:'',icon:'flag'};
    if(t==='depart')return {title:'Prenez la route',road,icon:'straight'};
    if(t==='exit roundabout'||t==='exit rotary')return {title:'Sortez du rond-point',road,icon:'slightRight'};
    if(t.includes('roundabout')||t==='rotary')return {title:m.exit?'Rond-point, sortie '+m.exit:'Au rond-point',road,icon:'round'};
    if(d==='uturn')return {title:'Faites demi-tour',road,icon:'uturn'};
    const side=d.includes('left')?'gauche':d.includes('right')?'droite':'';
    if(t==='fork'||t==='on ramp'||t==='off ramp'||t==='merge')return {title:(t==='off ramp'?'Prenez la sortie':t==='merge'?'Insérez-vous':'Prenez la voie')+(side?' à '+side:''),road,icon:side==='gauche'?'slightLeft':side==='droite'?'slightRight':'straight'};
    if(!side||t==='new name'||t==='notification')return {title:'Continuez tout droit',road,icon:'straight'};
    if(t==='continue')return {title:'Continuez'+(side?' vers la '+side:''),road,icon:side==='gauche'?'slightLeft':side==='droite'?'slightRight':'straight'};
    return {title:d.startsWith('slight')?'Serrez à '+side:'Tournez à '+side,road,icon:side==='gauche'?(d.startsWith('slight')?'slightLeft':'left'):(d.startsWith('slight')?'slightRight':'right')};
  }
  function spokenDistance(m){m=Math.max(0,m);if(m>=1000){const v=Math.round(m/100)/10;return v.toLocaleString('fr-FR')+(v===1?' kilomètre':' kilomètres')}const v=Math.max(10,Math.round(m/10)*10);return v+' mètres'}
  const roadVoice=road=>String(road||'').replace(/\bD\s*([0-9]+[A-Za-z]?)\b/g,'la départementale $1').replace(/\bN\s*([0-9]+[A-Za-z]?)\b/g,'la nationale $1').replace(/\bA\s*([0-9]+)\b/g,'l’autoroute $1');
  function voiceInstruction(m){const t=m.step.maneuver?.type||'',exit=m.step.maneuver?.exit,road=roadVoice(m.info.road);let title=m.info.title;
    if(t==='arrive')return 'vous arriverez à destination';
    if(m.info.icon==='round')title=exit?'au rond-point, prenez la '+exit+(exit===1?'re':'e')+' sortie':'entrez dans le rond-point';
    else title=title.charAt(0).toLowerCase()+title.slice(1);
    return title+(road?' sur '+road:'')
  }
  function navigationVoice(n,i,stage,distance,speed){const m=n.maneuvers[i],arrival=m.step.maneuver?.type==='arrive';
    let phrase=(stage===3&&!arrival?'':"Dans "+spokenDistance(distance)+", ")+voiceInstruction(m);
    // Warn of a genuinely close next maneuver, never replace its own announcement.
    const next=n.maneuvers[i+1],gap=next?next.at-m.at:Infinity;
    if(!arrival&&stage>=2&&next&&next.step.maneuver?.type!=='arrive'&&gap>=12&&gap<=Math.max(85,speed*6))phrase+=", puis "+voiceInstruction(next);
    return phrase.charAt(0).toUpperCase()+phrase.slice(1)+"."
  }
  function makeRoute(route){
    const steps=route.legs.flatMap(l=>l.steps||[]),segments=[],maneuvers=[];let total=0;
    if(!steps.length)throw Error('Instructions manquantes');
    for(let i=0;i<steps.length;i++){
      const s=steps[i],coords=s.geometry?.coordinates||[];
      maneuvers.push({step:s,at:total,info:instruction(s)});
      for(let j=1;j<coords.length;j++){const a=coords[j-1],b=coords[j],len=dist(a,b);if(len<.1)continue;segments.push({a,b,len,at:total,step:i});total+=len}
    }
    if(!segments.length&&route.distance>25)throw Error('Géométrie manquante');
    return {segments,maneuvers,total,route,progress:0,lastAt:0,offCount:0,offSince:0,said:new Set(),arrived:false,started:false};
  }
  function projection(seg,p){const cos=Math.cos(p[1]*rad),ax=(seg.a[0]-p[0])*cos,ay=seg.a[1]-p[1],dx=(seg.b[0]-seg.a[0])*cos,dy=seg.b[1]-seg.a[1];const t=Math.max(0,Math.min(1,-(ax*dx+ay*dy)/(dx*dx+dy*dy||1)));return {d:Math.hypot(ax+t*dx,ay+t*dy)*R*rad,along:seg.at+t*seg.len,point:[seg.a[0]+t*(seg.b[0]-seg.a[0]),seg.a[1]+t*(seg.b[1]-seg.a[1])],step:seg.step}}
  function update(n,pos,now=Date.now()){
    const p=[pos.lon,pos.lat],accuracy=Number.isFinite(pos.accuracy)?pos.accuracy:30;
    if(!Number.isFinite(pos.lat)||!Number.isFinite(pos.lon)||accuracy>65){n.offCount=0;n.offSince=0;return {weak:true}}
    if(n.lastAt&&now<=n.lastAt)return {weak:true};
    const gap=n.lastAt?(now-n.lastAt)/1000:1,dt=Math.min(60,gap);if(gap>12){n.offCount=0;n.offSince=0}n.lastAt=now;
    const speed=Math.max(0,pos.speed||0),limit=Math.max(100,dt*Math.max(20,speed+12)+80);
    let nearest=null,local=null;
    for(const seg of n.segments){const c=projection(seg,p);if(!nearest||c.d<nearest.d)nearest=c;
      if(c.along>=n.progress-55&&c.along<=n.progress+limit&&(!local||c.d+Math.abs(c.along-n.progress)*.035<local.d+Math.abs(local.along-n.progress)*.035))local=c;}
    const chosen=local&&local.d<Math.max(45,accuracy*1.3)&&local.d<(nearest?.d??Infinity)+25?local:nearest;
    const offset=chosen?.d??dist(p,n.maneuvers.at(-1).step.maneuver.location);
    // A precise, repeated deviation is meaningful in towns, but do not
    // misinterpret weak GPS fixes or an isolated jump as a wrong turn.
    const offThreshold=Math.max(34,accuracy*1.65+7,22+speed*1.2);
    const off=offset>offThreshold||!!(chosen&&n.started&&(chosen.along<n.progress-90||chosen.along>n.progress+limit+90));
    if(off){if(!n.offCount)n.offSince=now;n.offCount++}else{n.offCount=0;n.offSince=0;if(chosen)n.progress=Math.max(n.progress,chosen.along);}
    n.started=true;
    let i=n.maneuvers.findIndex((m,j)=>j>0&&m.at>n.progress+7);if(i<0)i=n.maneuvers.length-1;
    const m=n.maneuvers[i],remaining=Math.max(0,n.total-n.progress),distance=Math.max(0,m.at-n.progress);
    const goal=n.maneuvers.at(-1).step.maneuver.location,goalDist=dist(p,goal);
    const actualRemaining=Math.max(remaining,Math.min(goalDist,80));
    const arrived=!off&&accuracy<=35&&(!Number.isFinite(pos.speed)||pos.speed<=6)&&goalDist<=Math.max(18,Math.min(30,accuracy+10))&&remaining<30;
    const current=n.segments.find(s=>s.at+s.len>n.progress)||n.segments.at(-1);
    const stepDuration=()=>{if(!current)return 0;const s=n.maneuvers[current.step].step;const start=n.maneuvers[current.step].at,end=n.maneuvers[current.step+1]?.at??n.total;return s.duration*Math.max(0,1-(n.progress-start)/Math.max(1,end-start))+n.maneuvers.slice(current.step+1).reduce((a,x)=>a+(x.step.duration||0),0)};
    if(off||goalDist>55)n.arrived=false;let voice='';if(arrived&&!n.arrived){n.arrived=true;voice='Vous êtes arrivé à destination.'}
    if(!arrived&&!off&&!n.arrived){const stage=distance<=Math.max(24,speed*3)?3:distance<=Math.max(120,speed*12)?2:distance<=Math.max(350,speed*25)?1:0;const k=i+':'+stage;
      if(stage&&!n.said.has(k)){for(let t=1;t<=stage;t++)n.said.add(i+':'+t);voice=navigationVoice(n,i,stage,distance,speed);}}
    const routeHeading=current?bearing(current.a,current.b):null;
    // A very small visual snap is permitted only with a precise, consistent
    // measurement. The raw fix remains the source of all guidance decisions.
    const canSnap=!!(chosen&&!off&&speed>=1.5&&accuracy<=22&&offset<=Math.min(12,accuracy+4)&&Number.isFinite(pos.heading)&&Number.isFinite(routeHeading)&&Math.abs(((routeHeading-pos.heading+540)%360)-180)<55);
    return {info:m.info,distance,remaining:actualRemaining,seconds:stepDuration(),arrived:n.arrived&&!off,voice,off,reroute:n.offCount>=(accuracy<=30?3:4)&&now-n.offSince>=(accuracy<=30?2800:5000),point:chosen&&!off?chosen.point:p,visualPoint:canSnap?chosen.point:null,heading:routeHeading};
  }
  // Display only: interpolate between confirmed fixes, never predict future GPS coordinates.
  const clamp=(n,min,max)=>Math.max(min,Math.min(max,n));
  const angleDelta=(a,b)=>((b-a+540)%360)-180;
  const norm=a=>((a%360)+360)%360;
  // Mostly linear (no exaggerated acceleration on every GPS fix), with a
  // gentle ease at each end. Used by the native vector camera as well.
  const motionEase=t=>{t=clamp(t,0,1);return .72*t+.28*t*t*(3-2*t)};
  class Motion {
    constructor(){this.transition=null;this.lastFix=null;this.interval=1000;this.reduced=false}
    sample(now){
      const t=this.transition;if(!t)return null;
      const progress=t.duration?clamp((now-t.at)/t.duration,0,1):1,ease=motionEase(progress);
      const delta=angleDelta(t.from.heading,t.to.heading);
      // The visible turn is subtle and is driven by actual heading changes;
      // the body and wheels relax to neutral as the fix is reached.
      const turn=this.reduced||t.duration===0?0:clamp((t.from.steer||0)*(1-progress)+(t.moving?clamp(delta*.46,-22,22)*Math.sin(Math.PI*progress):0),-22,22);
      return {lat:t.from.lat+(t.to.lat-t.from.lat)*ease,lon:t.from.lon+(t.to.lon-t.from.lon)*ease,
        heading:norm(t.from.heading+delta*ease),steer:progress===1?0:turn,bank:progress===1?0:-turn*.13,done:progress===1};
    }
    // A compass sample may change the bearing, never the GPS coordinates or fix timestamp.
    orient(heading,now){const prev=this.transition?.to;if(!prev||!Number.isFinite(heading)||Math.abs(angleDelta(prev.heading,heading))<1.6)return null;const from=this.sample(now),to={...prev,heading:norm(heading)};const duration=this.reduced?0:220;return this.transition={from:duration?from:to,to,at:now,duration,moving:false}}
    push(pos,heading,now){
      const stamp=pos.timestamp??now;
      if(this.lastFix!==null&&stamp<=this.lastFix)return null;
      const prev=this.transition?.to,gap=this.lastFix===null?null:stamp-this.lastFix;
      if(gap!==null){if(gap>0&&gap<4000)this.interval=.7*this.interval+.3*gap;else this.interval=1000}
      this.lastFix=stamp;
      const to={lat:pos.lat,lon:pos.lon,heading:Number.isFinite(heading)?norm(heading):prev?.heading??0};
      if(!prev){return this.transition={from:to,to,at:now,duration:0,moving:false}}
      const meters=dist([prev.lon,prev.lat],[pos.lon,pos.lat]),stationary=Number.isFinite(pos.speed)?pos.speed<1.1:meters<4;
      if(stationary&&meters<=clamp((pos.accuracy??10)*.45,3,9)){to.lat=prev.lat;to.lon=prev.lon;to.heading=prev.heading}
      else if(stationary||Math.abs(angleDelta(prev.heading,to.heading))<2.5)to.heading=prev.heading;
      const from=this.sample(now);
      if(dist([prev.lon,prev.lat],[to.lon,to.lat])<.2&&Math.abs(angleDelta(prev.heading,to.heading))<.5)return null;
      // When GPS resumes after a gap, avoid visibly sliding across an
      // unobserved road. The marker immediately uses the confirmed fix.
      const jump=gap>4000||meters>Math.max(100,((pos.speed??15)+15)*(gap??1000)/1000+2*(pos.accuracy??10));
      const duration=this.reduced||jump?0:Math.round(clamp(this.interval*.98,280,1450));
      return this.transition={from:duration?from:to,to,at:now,duration,moving:!stationary&&meters>.5};
    }
  }
  // Stored itineraries are not a routing engine. Keep only the real compact
  // OSRM instructions and refuse to guide from an unrelated/ambiguous fix.
  const coordOK=p=>Array.isArray(p)&&p.length>=2&&Number.isFinite(p[0])&&Number.isFinite(p[1])&&Math.abs(p[0])<=180&&Math.abs(p[1])<=90;
  const pointOK=p=>p&&coordOK([p.lon,p.lat]);
  const keyPoint=p=>pointOK(p)?p.lon.toFixed(6)+','+p.lat.toFixed(6):'';
  function packLeg(leg,from,to,now=Date.now(),current=false){
    if(!pointOK(from)||!pointOK(to)||!Array.isArray(leg?.steps)||!leg.steps.length||!Number.isFinite(leg.distance)||leg.distance<0||!Number.isFinite(leg.duration)||leg.duration<0)return null;
    const steps=[];
    for(const s of leg.steps){const m=s.maneuver,c=s.geometry?.coordinates;if(!m||typeof m.type!=='string'||!coordOK(m.location)||!Array.isArray(c)||!c.length||!c.every(coordOK)||!Number.isFinite(s.duration)||s.duration<0)return null;
      steps.push({name:String(s.name||'').slice(0,200),ref:String(s.ref||'').slice(0,100),duration:s.duration,distance:Number.isFinite(s.distance)?s.distance:0,maneuver:{type:m.type,modifier:m.modifier||'',location:m.location.slice(0,2),...(Number.isFinite(m.exit)?{exit:m.exit}:{})},geometry:{type:'LineString',coordinates:c.map(p=>p.slice(0,2))}});
    }
    const last=steps.at(-1),first=steps[0];
    if(first.maneuver.type!=='depart'||last.maneuver.type!=='arrive'||dist(first.maneuver.location,[from.lon,from.lat])>200||dist(last.maneuver.location,[to.lon,to.lat])>200)return null;
    return {from:{lat:from.lat,lon:from.lon},to:{lat:to.lat,lon:to.lon},at:now,current:!!current,distance:leg.distance,duration:leg.duration,steps}
  }
  function unpackLeg(e){
    if(!e||!pointOK(e.from)||!pointOK(e.to)||!Array.isArray(e.steps)||!e.steps.length||!Number.isFinite(e.distance)||!Number.isFinite(e.duration))return null;
    const coordinates=[];for(const s of e.steps){const c=s.geometry?.coordinates;if(!Array.isArray(c)||!c.length||!c.every(coordOK)||!coordOK(s.maneuver?.location)||!Number.isFinite(s.duration)||s.duration<0)return null;for(const p of c){const last=coordinates.at(-1);if(!last||last[0]!==p[0]||last[1]!==p[1])coordinates.push(p)}}
    if(!coordinates.length)return null;if(coordinates.length===1)coordinates.push(coordinates[0]);
    return {distance:e.distance,duration:e.duration,geometry:{type:'LineString',coordinates},legs:[{steps:e.steps,duration:e.duration,distance:e.distance}]}
  }
  const freshLeg=(e,now)=>e&&Number.isFinite(e.at)&&now>=e.at&&now-e.at<=24*3600000;
  function cachedMatch(entries,pos,to,now=Date.now()){
    if(!pointOK(pos)||!pointOK(to)||!Number.isFinite(pos.accuracy)||pos.accuracy>35)return null;
    const p=[pos.lon,pos.lat],target=keyPoint(to),matches=[];
    for(const e of entries||[]){if(!freshLeg(e,now)||!pointOK(e.from)||!pointOK(e.to)||keyPoint(e.to)!==target)continue;
      const fromDist=dist(p,[e.from.lon,e.from.lat]);if(!e.current&&fromDist>75)continue;
      try{const route=unpackLeg(e);if(!route)continue;const nav=makeRoute(route);
        // A zero length route is valid only when the current fix is at its goal.
        if(!nav.segments.length){if(dist(p,nav.maneuvers.at(-1).step.maneuver.location)<=15)matches.push({entry:e,route,nav,offset:0,fromDist});continue}
        const candidates=nav.segments.map(seg=>({...projection(seg,p),heading:bearing(seg.a,seg.b)})).filter(c=>c.d<=Math.min(25,Math.max(14,pos.accuracy+7)));
        if(Number.isFinite(pos.heading)&&pos.speed>2){const delta=c=>Math.abs(((c.heading-pos.heading+540)%360)-180);for(let i=candidates.length-1;i>=0;i--)if(delta(candidates[i])>70)candidates.splice(i,1)}
        candidates.sort((a,b)=>a.d-b.d);const chosen=candidates[0];if(!chosen)continue;
        if(!e.current&&chosen.along>160)continue;
        // Intersecting/parallel portions can give the same GPS fix different instructions.
        if(candidates.some(c=>c.d<=chosen.d+8&&Math.abs(c.along-chosen.along)>90))continue;
        nav.progress=chosen.along;matches.push({entry:e,route,nav,offset:chosen.d,fromDist});
      }catch{}
    }
    matches.sort((a,b)=>a.offset-b.offset||a.fromDist-b.fromDist||b.entry.at-a.entry.at);
    const best=matches[0];if(!best)return null;
    if(matches.some(x=>x!==best&&x.offset<=best.offset+5&&keyPoint(x.entry.from)!==keyPoint(best.entry.from)&&Math.abs(x.fromDist-best.fromDist)<30))return null;
    return best
  }
  function cacheEntries(entries,newEntries,now=Date.now(),maxChars=900000){
    const map=new Map();for(const e of [...(entries||[]),...(newEntries||[])])if(freshLeg(e,now)&&pointOK(e.from)&&pointOK(e.to))map.set(keyPoint(e.from)+'>'+keyPoint(e.to),e);
    const arr=[...map.values()].sort((a,b)=>b.at-a.at).slice(0,160);
    // Keep an explicit size bound, with newest calculated guidance taking priority.
    let result=arr;while(result.length&&JSON.stringify(result).length>maxChars)result=result.slice(0,-1);
    return result
  }
  const api={dist,bearing,format,instruction,makeRoute,update,Motion,angleDelta,motionEase,packLeg,unpackLeg,cachedMatch,cacheEntries,freshLeg,keyPoint};root.HentNav=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
