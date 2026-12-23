// Задания, которые страница отдаёт в фоновый поток: X.W[имя](…аргументы, tick)
(function(){const F=function(X){'use strict';
const nop=()=>{};
const best=r=>{const m=new Map();for(const x of r){const k=x.t.toLowerCase().replace(/[^\p{L}\p{N}]/gu,'')||x.t,o=m.get(k);if(!o||(x.s??x.ev??0)>(o.s??o.ev??0))m.set(k,x)}return[...m.values()].sort((a,b)=>(b.s??b.ev??0)-(a.s??a.ev??0)).slice(0,20)};
const by=f=>(t,o,tick=nop)=>best(f(t,o,tick));
const words=(o={})=>{const r=[],lim=o.lim||400000;for(const w of X.candidates({keys:o.keys||[],num:o.num,deep:o.deep,max:o.max??9999})){r.push(w);if(r.length>=lim)break}return r};
X.W={
  auto:(t,o,tick)=>X.auto(t,o,tick),
  all:(t,o,tick=nop)=>{const J=X.jobs(t,o);let r=[];J.forEach(([n,f],i)=>{try{r=r.concat(f((l,q)=>tick(l||n,(i+(q||0))/J.length)))}catch(e){}});if(!r.length)throw Error('Ни один метод не подошёл: текст слишком короткий или не похож на буквенный шифр');return best(r)},
  vig:by(X.crackVig),mono:by(X.crackMono),dict:by(X.crackDict),column:by(X.crackColumn),routes:by(X.crackRoutes),square:by(X.crackSquare),hill:by(X.crackHill),enigma:by(X.crackEnigma),gem:by(X.crackGem),glue:by(X.crackGlue),
  homo:(t,o,tick)=>best(X.crackMono(t,{...o},tick)),
  xor:(b,o,tick)=>best(X.crackXor(b,o,tick)),
  codes:(im,tick)=>X.codes(im,tick),
  brute:(id,t,p)=>{const e=X.by[id],q={};for(const d of e.p)q[d.k]=d.v;return e.brute(t,{...q,...p}).map(r=>{const a=X.rate(r.t);return{...r,id,ev:a.l?a.ev:-9,s:a.l?a.ev:-9,lang:a.l}}).sort((a,b)=>b.s-a.s)},
  crib:(t,c,o)=>X.crib(t,c,o),anagram:(t,o)=>X.anagram(t,o),mask:(m,o)=>X.mask(m,o),
  zip:(b,o,tick)=>X.zipCrack(b,words(o),tick),
  sh:(b,o,tick)=>X.shCrack(b,['',...words({lim:60000,num:false,...o})],tick),
  og:(b,o,tick=nop)=>{tick('Разбираю JPEG',0);const bits=X.ogBits(b);const r=[];for(const[i,q]of(Array.isArray(bits)?bits:[bits]).entries()){const B=q.bits||q;for(const z of X.ogCrack(B,['Default key',...words({lim:20000,num:false,...o})],tick))r.push({...z,v:i})}return r.sort((a,b)=>b.j-a.j)},
  og1:(b,key)=>{const bits=X.ogBits(b),r=[];for(const q of Array.isArray(bits)?bits:[bits]){const d=X.outguess(q.bits||q,key||'Default key');if(d)r.push({key,d,j:X.ogJudge(d)})}return r.sort((a,b)=>b.j-a.j)},
  lsb:(im,tick)=>X.lsbScan(im,tick),wavlsb:b=>X.wavScan(b),
  spectro:(pcm,rate,o,tick)=>X.spectro(pcm,rate,o,tick),
  sound:(pcm,rate,tick=nop)=>{const r={};tick('Ищу Морзе',.1);try{r.morse=X.audioMorse(pcm,rate)}catch{}if(r.morse)try{r.text=X.run('morse',r.morse.code)}catch{}tick('Ищу тональный набор',.4);try{r.dtmf=X.audioDtmf(pcm,rate)}catch{}tick('Частоты',.8);try{r.tones=X.tones(pcm,rate)}catch{}return r},
  sstv:(pcm,rate,o,tick)=>X.sstv(pcm,rate,o,tick),
  factor:(n,o,tick)=>X.numInfo(BigInt(n),o,tick),
  rsa:(v,o,tick)=>X.rsa(v,o,tick),
  words,
};
};(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});})();
