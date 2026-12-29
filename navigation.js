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
    if(accuracy>65)return {weak:true};
    if(n.lastAt&&now<=n.lastAt)return {weak:true};
    const dt=n.lastAt?Math.min(60,(now-n.lastAt)/1000):1;n.lastAt=now;
    const speed=Math.max(0,pos.speed||0),limit=Math.max(100,dt*Math.max(20,speed+12)+80);
    let nearest=null,local=null;
    for(const seg of n.segments){const c=projection(seg,p);if(!nearest||c.d<nearest.d)nearest=c;
      if(c.along>=n.progress-55&&c.along<=n.progress+limit&&(!local||c.d+Math.abs(c.along-n.progress)*.035<local.d+Math.abs(local.along-n.progress)*.035))local=c;}
    const chosen=local&&local.d<Math.max(45,accuracy*1.3)&&local.d<(nearest?.d??Infinity)+25?local:nearest;
    const offset=chosen?.d??dist(p,n.maneuvers.at(-1).step.maneuver.location);
    const off=offset>Math.max(55,accuracy*1.7)||!!(chosen&&n.started&&(chosen.along<n.progress-90||chosen.along>n.progress+limit+90));
    if(off){if(!n.offCount)n.offSince=now;n.offCount++}else{n.offCount=0;n.offSince=0;if(chosen)n.progress=Math.max(n.progress,chosen.along);}
    n.started=true;
    let i=n.maneuvers.findIndex((m,j)=>j>0&&m.at>n.progress+7);if(i<0)i=n.maneuvers.length-1;
    const m=n.maneuvers[i],remaining=Math.max(0,n.total-n.progress),distance=Math.max(0,m.at-n.progress);
    const goal=n.maneuvers.at(-1).step.maneuver.location,goalDist=dist(p,goal);
    const actualRemaining=Math.max(remaining,Math.min(goalDist,80));
    const arrived=!off&&accuracy<=35&&(!Number.isFinite(pos.speed)||pos.speed<=6)&&goalDist<=Math.max(18,Math.min(30,accuracy+10))&&remaining<30;
    const current=n.segments.find(s=>s.at+s.len>n.progress)||n.segments.at(-1);
    const stepDuration=()=>{if(!current)return 0;const s=n.maneuvers[current.step].step;const start=n.maneuvers[current.step].at,end=n.maneuvers[current.step+1]?.at??n.total;return s.duration*Math.max(0,1-(n.progress-start)/Math.max(1,end-start))+n.maneuvers.slice(current.step+1).reduce((a,x)=>a+(x.step.duration||0),0)};
    let voice='';if(arrived&&!n.arrived){n.arrived=true;voice='Vous êtes arrivé à destination.'}
    if(!arrived&&!off&&!n.arrived){const stage=distance<=45?3:distance<=Math.max(200,speed*12)?2:distance<=Math.max(550,speed*25)?1:0;const k=i+':'+stage;
      if(stage&&!n.said.has(k)){for(let t=1;t<=stage;t++)n.said.add(i+':'+t);voice=(stage===3?'':`Dans ${format(distance)}, `)+m.info.title.toLowerCase()+(m.info.road?' sur '+m.info.road:'');}}
    return {info:m.info,distance,remaining:actualRemaining,seconds:stepDuration(),arrived:n.arrived,voice,off,reroute:n.offCount>=3&&now-n.offSince>=3500,point:chosen&&!off?chosen.point:p,heading:current?bearing(current.a,current.b):null};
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
  const api={dist,bearing,format,instruction,makeRoute,update,Motion,angleDelta,motionEase};root.HentNav=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
