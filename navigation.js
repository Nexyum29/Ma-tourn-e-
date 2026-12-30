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
    if(t.includes('roundabout')||t==='rotary'||t==='rotary turn')return {title:m.exit?'Rond-point, '+m.exit+(m.exit===1?'re':'e')+' sortie':'Au rond-point',road,icon:'round',exit:Number.isInteger(m.exit)&&m.exit>0&&m.exit<=20?m.exit:null};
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
    return {segments,maneuvers,total,route,progress:0,lastAt:0,offCount:0,offSince:0,offStrong:0,offStrongSince:0,said:new Set(),arrived:false,started:false};
  }
  function projection(seg,p){const cos=Math.cos(p[1]*rad),ax=(seg.a[0]-p[0])*cos,ay=seg.a[1]-p[1],dx=(seg.b[0]-seg.a[0])*cos,dy=seg.b[1]-seg.a[1];const t=Math.max(0,Math.min(1,-(ax*dx+ay*dy)/(dx*dx+dy*dy||1)));return {d:Math.hypot(ax+t*dx,ay+t*dy)*R*rad,along:seg.at+t*seg.len,point:[seg.a[0]+t*(seg.b[0]-seg.a[0]),seg.a[1]+t*(seg.b[1]-seg.a[1])],step:seg.step,segment:seg}}
  function update(n,pos,now=Date.now()){
    const p=[pos.lon,pos.lat],accuracy=Number.isFinite(pos.accuracy)?pos.accuracy:30;
    if(!Number.isFinite(pos.lat)||!Number.isFinite(pos.lon)||accuracy>65){n.offCount=0;n.offSince=0;n.offStrong=0;n.offStrongSince=0;return {weak:true}}
    if(n.lastAt&&now<=n.lastAt)return {weak:true};
    const gap=n.lastAt?(now-n.lastAt)/1000:1,dt=Math.min(60,gap);if(gap>12){n.offCount=0;n.offSince=0;n.offStrong=0;n.offStrongSince=0}n.lastAt=now;
    const speed=Math.max(0,pos.speed||0),limit=Math.max(100,dt*Math.max(20,speed+12)+80);
    const movingHeading=reliableHeading(pos);
    let nearest=null,local=null,aligned=null;
    for(const seg of n.segments){const c=projection(seg,p);if(!nearest||c.d<nearest.d)nearest=c;
      const inRange=c.along>=n.progress-55&&c.along<=n.progress+limit;
      if(inRange&&(!local||c.d+Math.abs(c.along-n.progress)*.035<local.d+Math.abs(local.along-n.progress)*.035))local=c;
      if(movingHeading!==null&&inRange&&c.d<=Math.max(15,accuracy+6)&&Math.abs(angleDelta(movingHeading,bearing(seg.a,seg.b)))<=65&&(!aligned||c.d<aligned.d))aligned=c;
    }
    let chosen=local&&local.d<Math.max(45,accuracy*1.3)&&local.d<(nearest?.d??Infinity)+25?local:nearest;
    // At a bend/intersection the GPS direction helps choose the real nearby
    // segment, rather than snapping to an adjacent or already passed branch.
    if(aligned&&chosen&&aligned.d<=chosen.d+7&&Math.abs(angleDelta(movingHeading,bearing(chosen.segment.a,chosen.segment.b)))>65)chosen=aligned;
    const offset=chosen?.d??dist(p,n.maneuvers.at(-1).step.maneuver.location);
    const delta=chosen&&movingHeading!==null?Math.abs(angleDelta(movingHeading,bearing(chosen.segment.a,chosen.segment.b))):0;
    const initialReverse=!!(n.reverseDeparture&&movingHeading!==null&&!aligned&&delta>=100&&n.progress<25&&n.segments[0]&&dist(p,n.segments[0].a)<=Math.max(18,accuracy+6));
    const wrongDirection=!!(chosen&&movingHeading!==null&&!aligned&&delta>=100&&!initialReverse);
    const missedTurn=!!(chosen&&movingHeading!==null&&!aligned&&delta>=75&&offset>=Math.max(10,accuracy+3)&&!initialReverse);
    // With accurate fixes react earlier, especially to a confirmed opposite
    // direction. Never recalculate from an isolated switch or weak GPS fix.
    const precise=accuracy<=16;
    const offThreshold=precise?Math.max(18,accuracy*1.35+5,Math.min(31,13+speed*.7)):
      Math.max(34,accuracy*1.5+7,22+speed*.9);
    const off=offset>offThreshold||wrongDirection||missedTurn||!!(chosen&&n.started&&(chosen.along<n.progress-(precise?40:90)||chosen.along>n.progress+limit+90));
    const strong=precise&&(wrongDirection||missedTurn||offset>Math.max(30,accuracy*2+9));
    if(off){
      if(!n.offCount)n.offSince=now;n.offCount++;
      if(strong){if(!n.offStrong)n.offStrongSince=now;n.offStrong=(n.offStrong||0)+1}
      else{n.offStrong=0;n.offStrongSince=0}
    }else{n.offCount=0;n.offSince=0;n.offStrong=0;n.offStrongSince=0;if(chosen)n.progress=Math.max(n.progress,chosen.along);}
    const reroute=off&&((n.offStrong>=2&&now-n.offStrongSince>=800)||n.offCount>=(accuracy<=30?3:4)&&now-n.offSince>=(accuracy<=30?1400:3500));
    n.started=true;
    let i=n.maneuvers.findIndex((m,j)=>j>0&&m.at>n.progress+7);if(i<0)i=n.maneuvers.length-1;
    const m=n.maneuvers[i],remaining=Math.max(0,n.total-n.progress),distance=Math.max(0,m.at-n.progress);
    const goal=n.maneuvers.at(-1).step.maneuver.location,goalDist=dist(p,goal);
    const actualRemaining=Math.max(remaining,Math.min(goalDist,80));
    const arrived=!off&&accuracy<=35&&(!Number.isFinite(pos.speed)||pos.speed<=6)&&goalDist<=Math.max(18,Math.min(30,accuracy+10))&&remaining<30;
    const current=n.segments.find(s=>s.at+s.len>n.progress)||n.segments.at(-1);
    const stepDuration=()=>{if(!current)return 0;const s=n.maneuvers[current.step].step;const start=n.maneuvers[current.step].at,end=n.maneuvers[current.step+1]?.at??n.total;return s.duration*Math.max(0,1-(n.progress-start)/Math.max(1,end-start))+n.maneuvers.slice(current.step+1).reduce((a,x)=>a+(x.step.duration||0),0)};
    if(off||goalDist>55)n.arrived=false;let voice='';if(arrived&&!n.arrived){n.arrived=true;voice='Vous êtes arrivé à destination.'}
    if(!arrived&&!off&&!n.arrived&&!initialReverse){const stage=distance<=Math.max(24,speed*3)?3:distance<=Math.max(120,speed*12)?2:distance<=Math.max(350,speed*25)?1:0;const k=i+':'+stage;
      if(stage&&!n.said.has(k)){for(let t=1;t<=stage;t++)n.said.add(i+':'+t);voice=navigationVoice(n,i,stage,distance,speed);}}
    // Use the segment matched by this fix, not the next segment selected
    // by monotonic guidance progress. At a junction the two can differ.
    const matchedSegment=chosen?.segment??current;
    const routeHeading=matchedSegment?bearing(matchedSegment.a,matchedSegment.b):null;
    // A very small visual snap is permitted only with a precise, consistent
    // measurement. The raw fix remains the source of all guidance decisions.
    const stationary=Number.isFinite(pos.speed)&&pos.speed<1.5;
    const alignedMotion=speed>=1.5&&movingHeading!==null&&Number.isFinite(routeHeading)&&Math.abs(angleDelta(routeHeading,movingHeading))<55;
    // Near the intended departure, a stationary fix may be placed on the road
    // within its uncertainty. A moving fix must also agree with the road direction.
    const canSnap=!!(chosen&&!off&&!initialReverse&&accuracy<=28&&
      (stationary?offset<=Math.min(23,Math.max(8,accuracy+6)):alignedMotion&&offset<=Math.min(19,accuracy+6)));
    // At low speed a bearing can be good enough to orient the drawing but
    // not to constrain routing or project the vehicle onto a different road.
    const displayCourse=visualCourse(pos,null).heading;
    const slowAligned=!!(chosen&&!off&&!initialReverse&&accuracy<=22&&offset<=Math.min(14,accuracy+5)&&
      displayCourse!==null&&Number.isFinite(routeHeading)&&Math.abs(angleDelta(routeHeading,displayCourse))<40);
    const visualHeading=(canSnap&&alignedMotion||slowAligned)?routeHeading:null;
    return {info:initialReverse?{title:"Rejoignez le tracé en sécurité",road:"",icon:"wait"}:m.info,distance,remaining:actualRemaining,seconds:stepDuration(),arrived:n.arrived&&!off,voice,off,reroute,wrongDirection,missedTurn,point:chosen&&!off?chosen.point:p,visualPoint:canSnap?chosen.point:null,visualHeading,heading:routeHeading,matched:!!(chosen&&!off&&!initialReverse),offset};
  }
  // Display only: interpolate between confirmed fixes, never predict future GPS coordinates.
  const clamp=(n,min,max)=>Math.max(min,Math.min(max,n));
  const angleDelta=(a,b)=>((b-a+540)%360)-180;
  const norm=a=>((a%360)+360)%360;
  // GPS bearing is useful only at speed, never a stationary compass bearing.
  function reliableHeading(pos){
    return pos&&Number.isFinite(pos.heading)&&pos.heading>=0&&pos.heading<360&&Number.isFinite(pos.speed)&&pos.speed>=3&&Number.isFinite(pos.accuracy)&&pos.accuracy<=22&&(!Number.isFinite(pos.headingAccuracy)||pos.headingAccuracy<=25)&&(!Number.isFinite(pos.speedAccuracy)||pos.speedAccuracy<=2.5)?pos.heading:null;
  }
  // The display course is slightly more tolerant at van manoeuvring speed
  // than the route-engine bearing filter. No compass/phone orientation.
  function visualCourse(pos,anchor){
    const moving=Number.isFinite(pos.speed)&&pos.speed>=1.5;
    const stopped=Number.isFinite(pos.speed)&&pos.speed<1.5;
    const goodAccuracy=Number.isFinite(pos.accuracy)&&pos.accuracy<=25&&pos.accuracy>=0;
    const goodBearing=Number.isFinite(pos.heading)&&pos.heading>=0&&pos.heading<360&&(!Number.isFinite(pos.headingAccuracy)||pos.headingAccuracy<=25)&&(!Number.isFinite(pos.speedAccuracy)||pos.speedAccuracy<=2.5);
    if(moving&&goodAccuracy&&goodBearing)return {heading:pos.heading,derived:false,anchor:pos};
    if(stopped||!anchor||!goodAccuracy||!Number.isFinite(anchor.accuracy)||anchor.accuracy>25||pos.timestamp-anchor.timestamp>12000)
      return {heading:null,derived:false,anchor:pos};
    const distance=dist([anchor.lon,anchor.lat],[pos.lon,pos.lat]);
    const threshold=Math.max(Number.isFinite(pos.speed)?8:11,Math.min(18,(pos.accuracy+anchor.accuracy)*.55));
    if(distance>=threshold&&(!Number.isFinite(pos.speed)||pos.speed>=1.5))
      return {heading:bearing([anchor.lon,anchor.lat],[pos.lon,pos.lat]),derived:true,anchor:pos};
    return {heading:null,derived:false,anchor};
  }
  function routeQuery(pos,directed=true,alternatives=true){
    const h=directed?reliableHeading(pos):null;
    const base='?overview=full&geometries=geojson&steps=true'+(alternatives?'&alternatives=true':'');
    return h===null?base:base+'&bearings='+Math.round(h)%360+',40;&radiuses='+Math.round(Math.max(28,pos.accuracy*2))+ ';';
  }
  // Score only routes the engine actually returns (no straight-line shortcut).
  function chooseRoute(routes,pos,mode='fastest'){
    const h=reliableHeading(pos),valid=[];
    for(const r of routes||[]){
      if(!Number.isFinite(r?.duration)||r.duration<0||!Number.isFinite(r?.distance)||r.distance<0||!Array.isArray(r.geometry?.coordinates)||!r.geometry.coordinates.length||!r.geometry.coordinates.every(coordOK))continue;
      try{
        const nav=makeRoute(r),first=nav.segments[0],start=first?bearing(first.a,first.b):null;
        valid.push({route:r,nav,forward:h===null||start===null||Math.abs(angleDelta(h,start))<=80});
      }catch{}
    }
    if(!valid.length)return null;
    // Prefer a feasible route in the current travel direction when one is
    // supplied. If none exists, preserve the actual engine route, including
    // a genuinely necessary turn-around; don't invent a shortcut.
    const forward=valid.filter(r=>r.forward),pool=forward.length?forward:valid;
    const fastest=pool.slice().sort((a,b)=>a.route.duration-b.route.duration||a.route.distance-b.route.distance)[0];
    if(mode==='shortest')return pool.slice().sort((a,b)=>a.route.distance-b.route.distance||a.route.duration-b.route.duration)[0];
    if(mode==='balanced'){const max=fastest.route.duration+Math.min(60,Math.max(15,fastest.route.duration*.08));return pool.filter(a=>a.route.duration<=max).sort((a,b)=>a.route.distance-b.route.distance||a.route.duration-b.route.duration)[0]}
    return fastest;
  }
  // Match a candidate without moving a cursor onto an unrelated or ambiguous road.
  function routeAnchor(n,pos){
    if(!n?.segments?.length||!pos||!Number.isFinite(pos.accuracy)||pos.accuracy>30)return null;
    const h=reliableHeading(pos),p=[pos.lon,pos.lat],limit=Math.min(32,Math.max(14,pos.accuracy+7)),candidates=[];
    for(const seg of n.segments){const c=projection(seg,p);if(c.d<=limit&&(h===null||Math.abs(angleDelta(h,bearing(seg.a,seg.b)))<=75))candidates.push(c)}
    candidates.sort((a,b)=>a.d-b.d);const c=candidates[0];if(!c||candidates.some(x=>x.d<=c.d+5&&Math.abs(x.along-c.along)>90))return null;return c;
  }
  function remainingRouteSeconds(n,progress){
    const seg=n.segments.find(s=>s.at+s.len>progress);if(!seg)return 0;
    const i=seg.step,start=n.maneuvers[i].at,end=n.maneuvers[i+1]?.at??n.total;
    return (n.maneuvers[i].step.duration||0)*clamp((end-progress)/Math.max(1,end-start),0,1)+n.maneuvers.slice(i+1).reduce((a,m)=>a+(m.step.duration||0),0);
  }
  // Sample the upcoming alternative at bounded intervals; put the time badge
  // on a genuinely different road, never on a section shared by the blue path.
  function alternativeLabel(primary,other,progress,primaryProgress){
    const remaining=other.total-progress,main=primary.segments.filter(s=>s.at+s.len>=primaryProgress-20);
    if(remaining<35||!main.length)return null;
    const stride=Math.max(24,remaining/45);let idx=0,best=null;
    for(let d=progress+Math.min(18,remaining/3);d<other.total-8;d+=stride){
      while(idx<other.segments.length-1&&other.segments[idx].at+other.segments[idx].len<d)idx++;
      const seg=other.segments[idx],t=clamp((d-seg.at)/seg.len,0,1),point=[seg.a[0]+(seg.b[0]-seg.a[0])*t,seg.a[1]+(seg.b[1]-seg.a[1])*t];
      let separation=Infinity;for(const m of main){separation=Math.min(separation,projection(m,point).d);if(separation<25)break}
      if(separation<35)continue;
      const score=Math.min(180,separation)-(d-progress)*.004;
      if(!best||score>best.score)best={point,score};
    }
    return best?.point||null;
  }
  function timeDelta(seconds){const n=Math.round(Math.abs(seconds)/60);return n===0?'≈ 0 min':(seconds<0?'−':'+')+n+' min'}
  function routeOptions(routes,selected,pos){
    const result=[selected];for(const r of routes||[]){if(r===selected.route||result.length>=3)continue;
      const c=chooseRoute([r],pos);if(c&&(!selected.forward||c.forward)&&!result.some(x=>x.route.geometry.coordinates.length===r.geometry.coordinates.length&&JSON.stringify(x.route.geometry.coordinates)===JSON.stringify(r.geometry.coordinates)))result.push(c);
    }return result;
  }
  function alternativeViews(main,options,pos){
    if(!main||!pos||pos.accuracy>30)return [];
    const primaryProgress=main.progress||0,base=remainingRouteSeconds(main,primaryProgress),out=[];
    for(let i=0;i<options.length;i++){const c=options[i];if(c.route===main.route)continue;const a=routeAnchor(c.nav,pos);if(!a)continue;
      const point=alternativeLabel(main,c.nav,a.along,primaryProgress);if(!point)continue;
      // Do not place two time labels on top of each other.
      if(out.some(v=>dist(v.point,point)<65))continue;
      const geometry=splitRoute({...c.nav,progress:a.along}).ahead;if(!geometry)continue;
      const delta=remainingRouteSeconds(c.nav,a.along)-base;out.push({idx:i,geometry,point,label:timeDelta(delta),delta,progress:a.along});
      if(out.length>=2)break;
    }return out;
  }
  // Reject isolated location teleports rather than hiding them with map animation.
  // A new area may be established after repeated, mutually consistent precise fixes.
  class FixGate{
    constructor(){this.last=null;this.pending=null}
    accept(pos){
      if(!this.last){this.last=pos;return true}
      const prev=this.last,dt=(pos.timestamp-prev.timestamp)/1000;if(dt<=0)return false;
      const d=dist([prev.lon,prev.lat],[pos.lon,pos.lat]),speed=Math.max(Number.isFinite(prev.speed)?prev.speed:0,Number.isFinite(pos.speed)?pos.speed:0);
      const plausible=Math.max(45,(Math.max(28,speed*1.6)+8)*dt+prev.accuracy+pos.accuracy);
      if(dt<=8&&d>plausible){const p=this.pending;this.pending=pos;
        if(!p||pos.accuracy>20||p.accuracy>20||pos.timestamp-p.timestamp<300||pos.timestamp-p.timestamp>2500||dist([p.lon,p.lat],[pos.lon,pos.lat])>Math.max(22,(pos.timestamp-p.timestamp)/1000*35+pos.accuracy+p.accuracy))return false;
      }
      this.pending=null;this.last=pos;return true;
    }
  }
  // A response computed from an old location may point behind a moving van.
  // If the latest fix has advanced, require a plausible match to its early
  // route segments before displaying turn instructions.
  function routeFitsPosition(nav,from,latest){
    if(!latest||!Number.isFinite(latest.accuracy)||latest.accuracy>65)return false;
    const p=[latest.lon,latest.lat],moved=dist([from.lon,from.lat],p);
    if(moved<=Math.max(18,latest.accuracy*1.4))return true;
    if(latest.accuracy>35)return false;
    const h=reliableHeading(latest),window=Math.max(100,moved*2+75);
    return nav.segments.some(seg=>{
      if(seg.at>window)return false;
      const q=projection(seg,p);
      return q.d<=Math.max(22,latest.accuracy*1.5)&& (h===null||Math.abs(angleDelta(h,bearing(seg.a,seg.b)))<=75);
    });
  }
  // At most three serial requests: bearing-aware query, ordinary fallback
  // on a supported engine rejection, or one refresh if the van has advanced.
  async function liveRoute(request,from,to,latest,check=()=>{},mode='fastest'){
    let start=from,directed=true,alternatives=true,refreshed=false;
    for(let i=0;i<3;i++){
      check();
      let data;
      try{data=await request([start,to],routeQuery(start,directed,alternatives))}
      catch(error){
        check();
        if(directed&&reliableHeading(start)!==null&&['NoSegment','NoRoute','InvalidOptions','InvalidValue','NotImplemented'].includes(error?.osrmCode)){
          directed=false;start=latest()||start;continue;
        }
        if(alternatives&&['InvalidOptions','InvalidValue','NotImplemented'].includes(error?.osrmCode)){
          alternatives=false;start=latest()||start;continue;
        }
        throw error;
      }
      check();
      const selected=chooseRoute(data?.routes,start,mode);
      if(!selected)throw Error('Trajet indisponible');
      const current=latest();
      if(routeFitsPosition(selected.nav,start,current)){selected.nav.reverseDeparture=!selected.forward;return {...selected,from:start,options:routeOptions(data.routes,selected,start)}};
      if(refreshed||!current)throw Error('Position modifiée pendant le calcul');
      start=current;directed=true;refreshed=true;
    }
    throw Error('Itinéraire à actualiser');
  }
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
  // Camera-only arrival mode. Two distinct precise stopped fixes are required.
  // Never infer delivery, never use a snapped/animated position for detection.
  class ArrivalGate{
    constructor(){this.reset()}
    reset(){this.key="";this.since=0;this.last=0;this.hits=0;this.active=false}
    update(key,pos,target,route,stationary,now=Date.now()){
      if(!key||key!==this.key){this.reset();this.key=key||""}
      if(!key||!pointOK(pos)||!pointOK(target)||!Number.isFinite(pos.timestamp)||now-pos.timestamp>4000||pos.timestamp>now+1000||!Number.isFinite(pos.accuracy)||pos.accuracy<0||pos.accuracy>22||!route||route.off||route.weak){this.reset();return false}
      const d=dist([pos.lon,pos.lat],[target.lon,target.lat]),speed=pos.speed,stable=stationary&&(!Number.isFinite(speed)||speed<=1.2)&&(!Number.isFinite(pos.speedAccuracy)||pos.speedAccuracy<=1.5);
      if(this.active){if(d>50||Number.isFinite(speed)&&speed>2.3||!stationary&&(!Number.isFinite(speed)||speed>1.5)||!route.arrived&&(!Number.isFinite(route.remaining)||route.remaining>55)){this.reset();return false}return true}
      const near=d<=Math.max(20,Math.min(35,pos.accuracy+12)),end=route.arrived||Number.isFinite(route.remaining)&&route.remaining<=35;
      if(!stable||!near||!end){this.since=0;this.hits=0;this.last=0;return false}
      if(pos.timestamp<=this.last)return false;
      if(!this.since||pos.timestamp-this.last>3500){this.since=pos.timestamp;this.hits=1}else this.hits++;
      this.last=pos.timestamp;if(this.hits>=2&&pos.timestamp-this.since>=1000)this.active=true;
      return this.active
    }
  }
  // Rendering helpers. Never mutate the route, stop order or GPS decisions.
  function vehicleScale(zoom){return clamp(.38+(zoom-9)*.07,.38,1)}
  function cameraZoom(speed,maneuver,remaining,previous=17){
    speed=Number.isFinite(speed)?Math.max(0,speed):0;
    let desired=speed>=24?15.7:speed>=16?16.2:speed>=9?16.7:17.2;
    if(Number.isFinite(maneuver)&&maneuver<Math.max(70,speed*6))desired=Math.max(desired,17.4);
    if(Number.isFinite(remaining)&&remaining<140&&speed<10)desired=Math.max(desired,18);
    if(Number.isFinite(remaining)&&remaining<45&&speed<4)desired=18.4;
    return Math.abs(desired-previous)<.22?previous:desired;
  }
  function splitRoute(n){
    const past=[],ahead=[];if(!n?.segments?.length)return {past:null,ahead:n?.route?.geometry||null};
    const push=(list,p)=>{const a=list.at(-1);if(!a||a[0]!==p[0]||a[1]!==p[1])list.push(p)};
    for(const seg of n.segments){
      const t=clamp((n.progress-seg.at)/seg.len,0,1);
      if(t>0){push(past,seg.a);push(past,[seg.a[0]+(seg.b[0]-seg.a[0])*t,seg.a[1]+(seg.b[1]-seg.a[1])*t])}
      if(t<1){push(ahead,[seg.a[0]+(seg.b[0]-seg.a[0])*t,seg.a[1]+(seg.b[1]-seg.a[1])*t]);push(ahead,seg.b)}
    }
    const geo=c=>c.length>=2?{type:'LineString',coordinates:c}:null;
    return {past:geo(past),ahead:geo(ahead)};
  }
  // Aggregate in screen space, independent of coordinates and zoom. A group
  // always retains its underlying stop identities, including identical points.
  function clusterStops(items,radius=42){
    const groups=[];
    for(const item of items){
      if(!Number.isFinite(item.x)||!Number.isFinite(item.y))continue;
      let nearest=null,best=radius;
      for(const g of groups){const d=Math.hypot(g.x-item.x,g.y-item.y);if(d<best){nearest=g;best=d}}
      if(!nearest){groups.push({x:item.x,y:item.y,items:[item]});continue}
      nearest.items.push(item);
      if(!nearest.items[0].active){nearest.x=nearest.items.reduce((v,p)=>v+p.x,0)/nearest.items.length;nearest.y=nearest.items.reduce((v,p)=>v+p.y,0)/nearest.items.length}
    }
    // Merge groups whose centers now overlap.
    for(let i=0;i<groups.length;i++)for(let j=i+1;j<groups.length;){
      const a=groups[i],b=groups[j];if(Math.hypot(a.x-b.x,a.y-b.y)>=radius){j++;continue}
      a.items.push(...b.items);groups.splice(j,1);
      const active=a.items.find(p=>p.active);a.x=active?.x??a.items.reduce((v,p)=>v+p.x,0)/a.items.length;a.y=active?.y??a.items.reduce((v,p)=>v+p.y,0)/a.items.length;j=i+1;
    }
    return groups;
  }
  // The planner keeps one badge per stop. Small, deterministic screen-space
  // offsets separate neighbours without changing their actual route coordinates.
  function plannerPins(items,zoom,bounds={},withLabels=true){
    const size=zoom<14?21:zoom<16?23:zoom<17?27:31,height=Math.round(size*.82),half=height/2,gap=2,stem=5,baseY=-(half+stem);
    const maxShift=zoom<14?55:zoom<17?62:70;
    const intersect=(a,b,pad=0)=>a.left<b.right+pad&&a.right>b.left-pad&&a.top<b.bottom+pad&&a.bottom>b.top-pad;
    const rect=(x,y,w,h=w)=>({left:x-w/2,right:x+w/2,top:y-h/2,bottom:y+h/2});
    const left=bounds.left??0,right=bounds.right??Infinity,top=bounds.top??0,bottom=bounds.bottom??Infinity;
    const visible=(b,pad=0)=>b.left>=left+pad&&b.right<=right-pad&&b.top>=top+pad&&b.bottom<=bottom-pad;
    const near=(i)=>i.x>=left-maxShift&&i.x<=right+maxShift&&i.y>=top-maxShift&&i.y<=bottom+maxShift;
    // Spatial index keeps exact overlap decisions, but checks only nearby rectangles.
    const grid=()=>{const bins=new Map(),cell=32,keys=(b,p=0)=>{const a=[];for(let x=Math.floor((b.left-p)/cell);x<=Math.floor((b.right+p)/cell);x++)for(let y=Math.floor((b.top-p)/cell);y<=Math.floor((b.bottom+p)/cell);y++)a.push(x+','+y);return a};
      return {add(b){for(const k of keys(b)){let list=bins.get(k);if(!list)bins.set(k,list=[]);list.push(b)}},hits(b,p){const seen=new Set();for(const k of keys(b,p))for(const o of bins.get(k)||[])seen.add(o);return [...seen].filter(o=>intersect(b,o,p))}}};
    const placed=[],occupied=[],index=grid(),offsets=[[0,baseY]];
    // Try fine radial steps, closest first: a badge should only move as much
    // as needed to separate it from a neighbour, not be pulled toward a screen edge.
    for(let r=5;r<=maxShift;r+=5)for(let k=0;k<12;k++){
      const angle=k*Math.PI/6;offsets.push([Math.round(Math.cos(angle)*r),baseY+Math.round(Math.sin(angle)*r)]);
    }
    const usable=items.filter(i=>Number.isFinite(i.x)&&Number.isFinite(i.y));
    for(const i of usable){
      let dx=0,dy=baseY,box=rect(i.x,i.y+baseY,size,height),best=Infinity;
      if(near(i)){
        for(const [ox,oy] of offsets){
          const candidate=rect(i.x+ox,i.y+oy,size,height);
          const collisions=index.hits(candidate,gap);
          const score=collisions.length*1000+Math.hypot(ox,oy-baseY);
          if(score<best){best=score;dx=ox;dy=oy;box=candidate}
          if(!collisions.length)break;
        }
        occupied.push(box);index.add(box);
      }
      placed.push({...i,dx,dy,size,height,baseY,box,label:null,visible:near(i)});
    }
    if(withLabels){
      // Never let labels cover a neighbouring badge, another label or a control.
      const blocked=grid();for(const b of [...occupied,...(bounds.blocked||[])])blocked.add(b);
      for(const pin of placed){
        if(!pin.visible||!pin.labelWidth||pin.status)continue;
        const w=Math.min(188,pin.labelWidth),h=22,cx=pin.x+pin.dx,cy=pin.y+pin.dy;
        for(const change of [0,-Math.min(38,w/4),Math.min(38,w/4)]){
          const lx=cx+change,ly=cy-half-4-h/2,b=rect(lx,ly,w,h);
          if(!visible(b,3)||blocked.hits(b,2).length)continue;
          blocked.add(b);pin.label={dx:change,width:w};break;
        }
      }
    }
    return placed;
  }
  // Public OSM road tags: only explicit numeric, unconditional road limits.
  // Never substitute OSRM travel speed, a road-class default, or guess from a town.
  function roadLimit(tags,direction){
    if(!tags||Object.keys(tags).some(k=>k.startsWith('maxspeed:')&&(k.includes('conditional')||k.includes('variable'))))return null;
    const raw=tags[direction?'maxspeed:forward':'maxspeed:backward']??tags.maxspeed;
    if(typeof raw!=='string'||!/^\d{1,3}$/.test(raw.trim()))return null;
    const v=Number(raw);return v>=5&&v<=130?v:null;
  }
  function matchedRoadLimit(ways,pos,result){
    if(!result?.matched||result.off||!Number.isFinite(result.heading)||!Number.isFinite(pos.accuracy)||pos.accuracy>18||result.offset>12)return null;
    const p=[pos.lon,pos.lat],candidates=[];
    for(const way of ways||[]){
      let best=null;const coords=way.geometry||[];
      for(let j=1;j<coords.length;j++){const a=[coords[j-1].lon,coords[j-1].lat],b=[coords[j].lon,coords[j].lat],len=dist(a,b);if(!Number.isFinite(len)||len<.5)continue;
        const q=projection({a,b,len,at:0},p);if(q.d>20)continue;
        const angle=Math.abs(angleDelta(result.heading,bearing(a,b))),dir=angle<=90,aligned=Math.min(angle,180-angle)<=32;
        // Nearby intersecting roads are ambiguity, not proof of a limit.
        const v=roadLimit(way.tags,dir);
        if(!best||q.d<best.d)best={d:q.d,v,aligned};
      }
      if(best)candidates.push(best);
    }
    candidates.sort((a,b)=>a.d-b.d);const first=candidates[0];if(!first||!first.aligned||first.d>Math.min(12,pos.accuracy+3)||first.v===null)return null;
    if(candidates.some(x=>x!==first&&x.d<=first.d+7&&(!x.aligned||x.v!==first.v)))return null;
    return first.v;
  }
  // A coarse cell, not a customer's address or a GPS trace, is sent on opt-in.
  class RoadLimits {
    constructor(fetcher=(...args)=>globalThis.fetch(...args)){this.fetcher=fetcher;this.cache=new Map();this.last=-Infinity;this.pending=null;this.generation=0}
    cell(p){const step=.02,y=Math.floor(p.lat/step)*step,x=Math.floor(p.lon/step)*step;return {key:y.toFixed(2)+','+x.toFixed(2),bbox:[y-.003,x-.003,y+step+.003,x+step+.003].map(v=>v.toFixed(3)).join(',')}}
    reset(){this.generation++;this.pending?.controller.abort();this.pending=null}
    get(p,now=Date.now()){
      const cell=this.cell(p),cached=this.cache.get(cell.key);
      if(cached&&now-cached.at<1800000)return cached.ways;
      if(this.pending||now-this.last<45000||!this.fetcher)return null;
      this.last=now;const generation=this.generation,controller=new AbortController();this.pending={controller};
      const query='[out:json][timeout:12];way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|road|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"]('+cell.bbox+');out geom;';
      const timer=setTimeout(()=>controller.abort(),15000);
      Promise.resolve().then(()=>this.fetcher('https://overpass-api.de/api/interpreter?data='+encodeURIComponent(query),{signal:controller.signal,credentials:'omit',cache:'no-store',referrerPolicy:'no-referrer'})).then(r=>r.ok?r.json():Promise.reject(Error('OSM'))).then(data=>{
        if(this.generation!==generation||!Array.isArray(data.elements)||data.remark)return;
        this.cache.set(cell.key,{at:now,ways:data.elements.filter(e=>e.type==='way'&&Array.isArray(e.geometry))});
        while(this.cache.size>12)this.cache.delete(this.cache.keys().next().value);
      }).catch(()=>{}).finally(()=>{clearTimeout(timer);if(this.pending?.controller===controller)this.pending=null});
      return null;
    }
  }
  const api={FixGate,ArrivalGate,routeAnchor,remainingRouteSeconds,alternativeViews,routeOptions,timeDelta,reliableHeading,visualCourse,routeQuery,chooseRoute,routeFitsPosition,liveRoute,vehicleScale,cameraZoom,splitRoute,clusterStops,plannerPins,roadLimit,matchedRoadLimit,RoadLimits,dist,bearing,format,instruction,makeRoute,update,Motion,angleDelta,motionEase,packLeg,unpackLeg,cachedMatch,cacheEntries,freshLeg,keyPoint};root.HentNav=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
