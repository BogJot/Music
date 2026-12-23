// Стеганография: коэффициенты JPEG, извлечение OutGuess и steghide. Написано по формату данных, без чужого кода.
(function(){const F=function(X){'use strict';
const {u16b,u16l,u32l}=X.U;
const ZZ=[0,1,8,16,9,2,3,10,17,24,32,25,18,11,4,5,12,19,26,33,40,48,41,34,27,20,13,6,7,14,21,28,35,42,49,56,57,50,43,36,29,22,15,23,30,37,44,51,58,59,52,45,38,31,39,46,53,60,61,54,47,55,62,63];
// Квантованные коэффициенты DCT по компонентам, без обратного преобразования
X.jpegCoef=b=>{const segs=X.jpgSegs(b),hd={},ha={};let fr=null,ri=0;
  const tab=d=>{let p=0;while(p+17<=d.length){const t=d[p++],c=d.subarray(p,p+16);p+=16;let n=0;for(const x of c)n+=x;const v=d.subarray(p,p+n);p+=n;const mn=[],mx=[],vp=[];let code=0,k=0;for(let i=0;i<16;i++){vp[i]=k-code;mx[i]=c[i]?code+c[i]-1:-1;code+=c[i];k+=c[i];code<<=1}(t>>4?ha:hd)[t&15]={mx,vp,v}}};
  for(const s of segs){const d=s.d;
    if(s.m===0xc4)tab(d);else if(s.m===0xdd)ri=u16b(d,0);
    else if(s.m===0xc0||s.m===0xc1||s.m===0xc2){fr={prog:s.m===0xc2,h:u16b(d,1),w:u16b(d,3),c:[]};for(let i=0;i<d[5];i++)fr.c.push({id:d[6+i*3],H:d[7+i*3]>>4,V:d[7+i*3]&15});fr.mh=Math.max(...fr.c.map(c=>c.H));fr.mv=Math.max(...fr.c.map(c=>c.V));fr.mx=Math.ceil(fr.w/8/fr.mh);fr.my=Math.ceil(fr.h/8/fr.mv);if(fr.w*fr.h>4e7)throw Error('Картинка слишком большая');
      fr.c.forEach(c=>{c.bw=Math.ceil(Math.ceil(fr.w*c.H/fr.mh)/8);c.bh=Math.ceil(Math.ceil(fr.h*c.V/fr.mv)/8);c.W=fr.mx*c.H;c.Hh=fr.my*c.V;c.q=new Int16Array(c.W*c.Hh*64)})}
    else if(s.m>0xc2&&s.m<0xd0&&s.m!==0xc8&&s.m!==0xcc)throw Error('Такой вид сжатия JPEG не поддерживается');
    else if(s.m===0xda){if(!fr)throw Error('Повреждённый JPEG');const n=d[0],cs=[];for(let i=0;i<n;i++){const c=fr.c.find(c=>c.id===d[1+i*2]);c.dc=hd[d[2+i*2]>>4];c.ac=ha[d[2+i*2]&15];cs.push(c)}const ss=d[1+n*2],se=d[2+n*2],ah=d[3+n*2]>>4,al=d[3+n*2]&15;scan(cs,ss,se,ah,al,s.o+4+s.n)}}
  if(!fr)throw Error('Повреждённый JPEG');
  function scan(cs,ss,se,ah,al,p){let bb=0,bc=0,eob=0,dead=false;
    const bit=()=>{if(!bc){bb=b[p++];if(bb===undefined){dead=true;bb=0}if(bb===0xff){const m=b[p];if(m===0)p++;else{dead=true;p--;bb=0}}bc=8}return bb>>--bc&1},
    hf=t=>{let c=0;for(let i=0;i<16;i++){c=c<<1|bit();if(c<=t.mx[i])return t.v[t.vp[i]+c];if(dead)return 0}return 0},rc=n=>{let v=0;while(n--)v=v<<1|bit();return v},ext=n=>{if(!n)return 0;const v=rc(n);return v<1<<(n-1)?v-(1<<n)+1:v};
    const blk=(c,o)=>{const q=c.q;if(!fr.prog){c.p+=ext(hf(c.dc));q[o]=c.p;for(let k=1;k<64;){const r=hf(c.ac),s=r&15;if(!s){if(r<0xf0)break;k+=16;continue}k+=r>>4;q[o+ZZ[k]]=ext(s);k++}return}
      if(!ss){if(!ah){c.p+=ext(hf(c.dc));q[o]=c.p<<al}else if(bit())q[o]|=1<<al;return}
      if(!ah){if(eob){eob--;return}for(let k=ss;k<=se;){const r=hf(c.ac),s=r&15,z=r>>4;if(!s){if(z<15){eob=(1<<z)-1+rc(z);break}k+=16;continue}k+=z;q[o+ZZ[k]]=ext(s)*(1<<al);k++}return}
      const p1=1<<al,ref=i=>{if(bit()&&!(q[i]&p1))q[i]+=q[i]>0?p1:-p1};let k=ss;if(!eob)for(;k<=se;k++){const r=hf(c.ac);let z=r>>4,v=0;if(r&15)v=bit()?p1:-p1;else if(z<15){eob=(1<<z)+rc(z);break}for(;k<=se;k++){const i=o+ZZ[k];if(q[i])ref(i);else{if(!z){if(v)q[i]=v;break}z--}}if(dead)break}if(eob){for(;k<=se;k++){const i=o+ZZ[k];if(q[i])ref(i)}eob--}};
    cs.forEach(c=>c.p=0);const one=cs.length===1,tot=one?cs[0].bw*cs[0].bh:fr.mx*fr.my;let left=ri;
    for(let m=0;m<tot;m++){if(ri&&!left){bc=0;dead=false;while(p<b.length&&!(b[p]===0xff&&b[p+1]>=0xd0&&b[p+1]<=0xd7)){if(b[p]===0xff&&b[p+1]&&b[p+1]!==0xff)return;p++}p+=2;cs.forEach(c=>c.p=0);eob=0;left=ri}left--;
      if(one){const c=cs[0];blk(c,((m/c.bw|0)*c.W+m%c.bw)*64)}else{const my=m/fr.mx|0,mx=m%fr.mx;for(const c of cs)for(let v=0;v<c.V;v++)for(let h=0;h<c.H;h++)blk(c,((my*c.V+v)*c.W+mx*c.H+h)*64)}}}
  return fr};

/* ---------- OutGuess ---------- */
class RC4{constructor(){this.s=Uint8Array.from({length:256},(_,i)=>i);this.i=this.j=0}
  add(d){const s=this.s;this.i=this.i-1&255;for(let n=0;n<256;n++){this.i=this.i+1&255;const a=s[this.i];this.j=this.j+a+d[n%d.length]&255;s[this.i]=s[this.j];s[this.j]=a}}
  byte(){const s=this.s;this.i=this.i+1&255;const a=s[this.i];this.j=this.j+a&255;const b=s[this.j];s[this.i]=b;s[this.j]=a;return s[a+b&255]}
  word(){return(this.byte()*16777216+this.byte()*65536+this.byte()*256+this.byte())}
  copy(){const r=new RC4();r.s=this.s.slice();r.i=this.i;r.j=this.j;return r}}
const rcKey=(t,k)=>{const r=new RC4();r.add(X.md5(X.s2b(t+k)));return r};
X.ogBits=b=>{const f=X.jpegCoef(b),out=[];const multi=f.c.length>1;
  const put=(c,o)=>{for(let k=0;k<64;k++){const v=c.q[o+k]&0xffff;if(v>1)out.push(v&1)}};
  if(!multi){const c=f.c[0];for(let y=0;y<c.bh;y++)for(let x=0;x<c.bw;x++)put(c,(y*c.W+x)*64)}
  else for(let my=0;my<f.my;my++)for(let mx=0;mx<f.mx;mx++)for(const c of f.c)for(let v=0;v<c.V;v++)for(let h=0;h<c.H;h++){const y=my*c.V+v,x=mx*c.H+h;if(y<c.bh&&x<c.bw)put(c,(y*c.W+x)*64)}
  return Uint8Array.from(out)};
X.outguess=(bits,key='Default key',hdr)=>{const n=bits.length,nb=n>>3,enc=rcKey('Encryption',key),tas=enc.copy(),it=rcKey('Seeding',key);let sm=32,off=it.word()%sm;const x32=Math.floor(n/32);
  const rd=()=>{let v=0;for(let i=0;i<8;i++){v|=(bits[off]||0)<<i;off+=it.word()%sm+1}return v};
  const h=[rd(),rd(),rd(),rd()].map(x=>x^enc.byte()),seed=h[0]|h[1]<<8,len=h[2]|h[3]<<8;if(hdr)return{seed,len,ok:len>0&&len<=nb};if(!len||len>nb)return null;
  it.add([seed&255,seed>>8]);const out=new Uint8Array(len);for(let i=0;i<len;i++){const lf=n-off,adj=lf>x32?2:2-((x32-lf)/x32);sm=Math.max(1,Math.trunc(adj*lf/(8*(len-i))));out[i]=rd()^tas.byte();if(off>n+4096)return null}return out};
// Заголовок OutGuess не проверяется, поэтому смотрим, похож ли результат на текст или известный файл
X.ogJudge=d=>{if(!d||d.length<2)return 0;const m=X.magicOf(d);if(m&&!/BMP|MP3|EXE|ICO/.test(m.n))return 90;const s=X.utf8(d);if(s!==null){const p=[...s].filter(c=>c>=' '||/[\n\r\t]/.test(c)).length/[...s].length;if(p>.97&&d.length>=4)return 60+Math.min(30,d.length)}let k=0;for(const c of d)if(c>=32&&c<127||c===10||c===13)k++;return k/d.length>.9&&d.length>12?50:0};
X.ogCrack=(bits,words,tick)=>{const r=[];for(let i=0;i<words.length;i++){if(tick&&i%500===0)tick('OutGuess, пароль '+(i+1)+' из '+words.length,i/words.length);const h=X.outguess(bits,words[i],true);if(!h.ok)continue;const d=X.outguess(bits,words[i]),j=X.ogJudge(d);if(j)r.push({key:words[i],d,j});if(j>70&&d.length>16)break}return r.sort((a,b)=>b.j-a.j)};

/* ---------- steghide ---------- */
// Отсчёты носителя: v = значения, m = модуль, k = отсчётов на одно значение, bits = бит в значении
X.shCarrier=b=>{const t=X.magicOf(b);if(t&&t.n==='JPEG'){const f=X.jpegCoef(b),a=[];for(const c of f.c)for(let y=0;y<c.bh;y++)for(let x=0;x<c.bw;x++){const o=(y*c.W+x)*64;for(let k=0;k<64;k++){const v=c.q[o+k];if(v)a.push(v&1)}}return{v:Uint8Array.from(a),m:2,k:3,bits:1}}
  if(t&&t.n==='BMP'){const p=X.bmp(b),n=p.w*p.h,v=new Uint8Array(n),at=(x,y)=>p.off+y*p.rb;if(p.bd===24||p.bd===32){for(let y=0,i=0;y<p.h;y++)for(let x=0;x<p.w;x++){const o=p.off+y*p.rb+x*p.bd/8,B=b[o]&1,G=b[o+1]&1,R=b[o+2]&1;v[i++]=(R^G)<<1|(R^B)}return{v,m:4,k:2,bits:2}}
    const big=p.bd===8;for(let y=0,i=0;y<p.h;y++)for(let x=0;x<p.w;x++){const o=at(x,y),bi=x*p.bd;v[i++]=(b[o+(bi>>3)]>>(8-p.bd-(bi&7))&((1<<p.bd)-1))%(big?4:2)}return big?{v,m:4,k:3,bits:2}:{v,m:2,k:2,bits:1}}
  if(X.U.lat(b,0,4)==='RIFF'&&X.U.lat(b,8,4)==='WAVE'){const w=X.wav(b),by=w.f.bits>>3,n=Math.floor(w.d.n/by),v=new Uint8Array(n);for(let i=0;i<n;i++)v[i]=b[w.d.o+i*by]&1;return{v,m:2,k:2,bits:1}}
  throw Error('steghide прячет данные только в JPEG, BMP, WAV и AU')};
const shRead=(c,pw)=>{const h=X.md5(X.s2b(pw));let s=(u32l(h,0)^u32l(h,4)^u32l(h,8)^u32l(h,12))>>>0;const n=c.v.length,mp=new Map();let j=0;
  const smp=()=>{if(j>=n)throw Error('Данные обрываются');s=(Math.imul(1367208549,s)+1)>>>0;const k=j+Math.floor(s/4294967296*(n-j));const vk=mp.has(k)?mp.get(k):k,vj=mp.has(j)?mp.get(j):j;mp.set(k,vj);mp.delete(j);j++;return vk};
  let q=0,nq=0;return cnt=>{const out=new Uint8Array(cnt);for(let i=0;i<cnt;i++){if(!nq){let v=0;for(let z=0;z<c.k;z++)v+=c.v[smp()];q=v%c.m;nq=c.bits}out[i]=q&1;q>>=1;nq--}return out}};
const num=(a,o,n)=>{let v=0;for(let i=0;i<n;i++)if(a[o+i])v+=2**i;return v},pack=a=>{const r=new Uint8Array(a.length>>3);for(let i=0;i<r.length*8;i++)r[i>>3]|=a[i]<<(i&7);return r};
const ALG={0:['без шифрования'],2:['AES','AES',32,16],3:['rijndael-192'],4:['rijndael-256'],16:['Blowfish','Blowfish',56,8],17:['DES','DES',8,8],18:['3DES','TripleDES',24,8]},MD={0:'ECB',1:'CBC',2:'OFB',3:'CFB'};
X.shKey=(pw,n)=>{const p=X.s2b(pw);let k=[],h;while(k.length<n){h=[...X.md5(Uint8Array.from([...p,...k]))];k.push(...h)}return Uint8Array.from(k.slice(0,n))};
const crcB=d=>{let c=-1;for(const b of d){c^=b<<24;for(let k=0;k<8;k++)c=c<0?c<<1^0x04c11db7:c<<1}return~c>>>0};
X.shMagic=(c,pw)=>num(shRead(c,pw)(24),0,24)===0x73688d;
X.steghide=(b,pw='',car)=>{const c=car||X.shCarrier(b),rd=shRead(c,pw);if(num(rd(24),0,24)!==0x73688d)return null;let ver=0;while(rd(1)[0])ver++;if(ver)throw Error('Новая версия формата steghide');const am=rd(8),al=num(am,0,5),mo=num(am,5,3),nb=num(rd(32),0,32);const A=ALG[al];if(!A)throw Error('Незнакомый шифр steghide, номер '+al);let bits;
  if(al===0)bits=rd(nb);else{if(!A[1]||!MD[mo])throw Error(`Внутри шифр ${A[0]}, он не поддерживается. Распакуйте программой steghide с тем же паролем.`);const bs=A[3],n=bs+Math.ceil(nb/8/bs)*bs,raw=pack(rd(n*8)),C=X.CJ();const W=u=>C.lib.WordArray.create(u),key=X.shKey(pw,A[2]);const nop=C.pad.NoPadding;let o;
    if(mo>1){const E=C.algo[A[1]].createEncryptor(W(key),{mode:C.mode.ECB,padding:nop}),sr=raw.slice(0,bs),d=raw.slice(bs);o=new Uint8Array(d.length);for(let i=0;i<d.length;i++){E.reset();const k=X.wa2b(E.finalize(W(sr.slice())))[0];o[i]=d[i]^k;sr.copyWithin(0,1);sr[bs-1]=mo===3?d[i]:k}}
    else o=X.wa2b(C[A[1]].decrypt({ciphertext:W(raw.slice(bs))},W(key),{mode:C.mode[MD[mo]],iv:W(raw.slice(0,bs)),padding:nop}));bits=new Uint8Array(nb);for(let i=0;i<nb;i++)bits[i]=o[i>>3]>>(i&7)&1}
  let p=0;if(bits[p++]){const n=num(bits,p,32);p+=32;const z=X.inflate(pack(bits.subarray(p)));bits=new Uint8Array(n);for(let i=0;i<n;i++)bits[i]=z[i>>3]>>(i&7)&1;p=0}
  let crc=null;if(bits[p++]){crc=num(bits,p,32);p+=32}let nm=[];for(;;){const x=num(bits,p,8);p+=8;if(!x||p>=bits.length)break;nm.push(x)}const d=pack(bits.subarray(p));return{name:X.utf8(Uint8Array.from(nm))||'',d,alg:A[0]+(al?', '+MD[mo]:''),ok:crc===null?null:crc===crcB(d)}};
X.shCrack=(b,words,tick)=>{const c=X.shCarrier(b);for(let i=0;i<words.length;i++){if(tick&&i%1000===0)tick('steghide, пароль '+(i+1)+' из '+words.length,i/words.length);if(X.shMagic(c,words[i]))return words[i]}return null};
X.CJ=()=>{if(!globalThis.CryptoJS)throw Error('Модуль шифров ещё не загрузился');return globalThis.CryptoJS};
X.wa2b=w=>{const n=w.sigBytes,r=new Uint8Array(Math.max(0,n));for(let i=0;i<n;i++)r[i]=w.words[i>>>2]>>>(24-i%4*8);return r};
};(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});})();
