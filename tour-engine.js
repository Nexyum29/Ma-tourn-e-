/* Hent Mat V19 – priority-constrained ordering and pause-aware ETA, independent of UI. */
(function(root){
  const minute=v=>v?+v.slice(0,2)*60+ +v.slice(3):null;
  const priority=s=>s?.priority==='first'?0:s?.priority==='last'?2:1;
  function simulate(order,M,list,dep,svc,ret,pause={}){
    const pauseAt=minute(pause.time),pauseDuration=Math.max(0,Number(pause.duration)||0),pauseEnd=pauseAt==null?null:pauseAt+pauseDuration;
    const wait=t=>pauseDuration&&pauseAt!=null&&t>=pauseAt&&t<pauseEnd?pauseEnd:t;
    const travel=(t,d)=>{t=wait(t);return pauseDuration&&pauseAt!=null&&t<pauseAt&&t+d>pauseAt?t+d+pauseDuration:t+d};
    let t=dep,prev=0,late=0,drive=0;const at=[];
    for(const i of order){
      const s=list[i],d=M[prev][i+1],duration=s.dur!==''&&s.dur!=null?Math.max(0,Number(s.dur)||0):svc;
      drive+=d;let a=travel(t,d);if(s.from)a=Math.max(a,minute(s.from));a=wait(a);
      if(s.constraint==='Fermeture entre midi et deux'&&a<840&&a+duration>720)a=840;
      if(pauseDuration&&pauseAt!=null&&a<pauseAt&&a+duration>pauseAt)a=pauseEnd;
      a=wait(a);at.push(a);if(s.to)late+=Math.max(0,a-minute(s.to));t=a+duration;prev=i+1;
    }
    if(ret!=null){const d=M[prev][ret];drive+=d;t=travel(t,d)}
    return {at,late,end:t,drive,cost:late*1000+t+drive*.1};
  }
  // Estimation dans l'ordre actuellement suivi : trajet GPS courant, trajets
  // entre les arrêts, durées sur place, fenêtres horaires, pause et retour.
  function remainingEnd(list,seconds,followingMinutes,dep,svc,hasEnd,pause={}){
    if(!Number.isFinite(seconds)||seconds<0||!Number.isFinite(dep))return null;
    const count=list.length+(hasEnd?1:0);
    if(!count)return dep;
    if(followingMinutes.length!==count-1||followingMinutes.some(d=>!Number.isFinite(d)||d<0))return null;
    const legs=[seconds/60,...followingMinutes];
    // simulate ne parcourt que les arcs consécutifs pour cet ordre.
    const M=Array.from({length:count},(_,i)=>({[i+1]:legs[i]}));
    return simulate(list.map((_,i)=>i),M,list,dep,svc,hasEnd?list.length+1:null,pause).end;
  }
  async function optimize(M,list,dep,svc,ret,check=()=>{},pause={},forced=-1){
    const ids=list.map((_,i)=>i),rank=i=>i===forced?-1:priority(list[i]),sortGroup=o=>o.slice().sort((a,b)=>rank(a)-rank(b));
    const valid=o=>o.every((v,i)=>!i||rank(o[i-1])<=rank(v));
    const near=[],left=[...ids];let p=0;while(left.length){left.sort((a,b)=>rank(a)-rank(b)||M[p][a+1]-M[p][b+1]);const n=left.shift();near.push(n);p=n+1}
    const due=sortGroup([...ids].sort((a,b)=>(minute(list[a].to)??1e4)-(minute(list[b].to)??1e4)));
    const cost=o=>simulate(o,M,list,dep,svc,ret,pause).cost;
    let best=null,bc=Infinity,chunkAt=performance.now(),checks=0; const large=list.length>60,deadline=performance.now()+(large?6500:24000);
    const seeds=[sortGroup(ids),near,due].map(o=>({o,c:cost(o)})).sort((a,b)=>a.c-b.c);best=seeds[0].o;bc=seeds[0].c;
    for(let o of seeds.map(s=>s.o)){
      let c=cost(o),better=true;
      let passes=0;while(better&&passes++<(large?3:12)&&performance.now()<deadline){better=false;
        for(let i=0;i<o.length&&performance.now()<deadline;i++)for(let j=0;j<o.length&&performance.now()<deadline;j++){
          if(i===j||rank(o[i])!==rank(o[j]))continue;
          const moved=o.slice();moved.splice(j,0,moved.splice(i,1)[0]);
          const tries=[moved];if(i<j)tries.push([...o.slice(0,i),...o.slice(i,j+1).reverse(),...o.slice(j+1)]);
          for(const n of tries){if(!valid(n))continue;const v=cost(n);if(v<c-1e-6){o=n;c=v;better=true}}
          if((++checks%64===0)&&performance.now()-chunkAt>12){await new Promise(r=>setTimeout(r,0));check();chunkAt=performance.now()}
        }
      }
      if(c<bc){best=o;bc=c}
    }
    check();return best||[];
  }
  const api={simulate,optimize,priority,remainingEnd};root.HentTour=api;if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
