// Современная криптография: AES и другие, хеши, RSA, PGP. Шифры и часть хешей берутся из crypto-js, PGP из openpgp.js
(function(){const F=function(X){'use strict';
const W=u=>X.CJ().lib.WordArray.create(u),un=w=>X.wa2b(w);
/* ---------- симметричные шифры ---------- */
X.SYM={AES:{n:'AES',k:[16,24,32],b:16},DES:{n:'DES',k:[8],b:8},TripleDES:{n:'3DES',k:[24,16],b:8},Blowfish:{n:'Blowfish',k:null,b:8},RC4:{n:'RC4',k:null,b:0},Rabbit:{n:'Rabbit',k:[16],b:0}};
X.SMODE=['CBC','ECB','CTR','CFB','OFB'];
const saltedOf=d=>d.length>16&&X.U.lat(d,0,8)==='Salted__';
const evp=(h,pw,salt,n)=>{let k=[],p=[];while(k.length<n){p=[...un(X.CJ()[h](W(Uint8Array.from([...p,...pw,...salt]))))];k.push(...p)}return Uint8Array.from(k.slice(0,n))};
let pbC=null;const pbk=(pw,salt,it,n)=>{const id=[pw,X.hex(salt),it].join('|');if(!pbC||pbC.id!==id){const C=X.CJ();pbC={id,b:un(C.PBKDF2(W(X.s2b(pw)),W(salt),{keySize:12,iterations:it,hasher:C.algo.SHA256}))}}return pbC.b.slice(0,n)};
X.symRaw=(alg,mode,d,key,iv,enc,pad)=>{const C=X.CJ(),o={mode:C.mode[mode||'CBC'],padding:pad===false||/CTR|CFB|OFB/.test(mode)?C.pad.NoPadding:C.pad.Pkcs7},A=C[alg==='3DES'?'TripleDES':alg];if(iv&&mode!=='ECB'&&alg!=='RC4')o.iv=W(iv);if(enc)return un(A.encrypt(W(d),W(key),o).ciphertext);return un(A.decrypt({ciphertext:W(d)},W(key),o))};
const fit=(k,sizes)=>{if(!sizes)return k;const n=sizes.find(s=>s>=k.length)||sizes[sizes.length-1];if(sizes[0]===24&&k.length===16)return Uint8Array.from([...k,...k.slice(0,8)]);const r=new Uint8Array(n);r.set(k.subarray(0,n));return r};
// Ключ: text (дополняется нулями), hex, b64, md5, sha256; pass = как в openssl enc
X.symKey=(s,f)=>f==='hex'?X.unhex(s):f==='b64'?X.b64d(s):f==='md5'?X.md5(X.s2b(s)):f==='sha256'?X.sha256(X.s2b(s)):X.s2b(s);
X.symDec=(d,p)=>{const S=X.SYM[p.alg];if(!S)throw Error('Неизвестный шифр');if(p.kf==='pass'){const z=saltedOf(d),salt=z?d.slice(8,16):new Uint8Array(0),b=z?d.slice(16):d,kl=p.alg==='AES'?+(p.ks||32):p.alg==='Blowfish'?16:S.k?S.k[0]:16,L=S.b||(p.alg==='Rabbit'?8:0);let m;if(p.kdf==='pbkdf2')m=pbk(p.key,salt,+(p.it||10000),kl+L);else m=evp(p.kdf==='sha256'?'SHA256':'MD5',X.s2b(p.key),salt,kl+L);return X.symRaw(p.alg,p.mode,b,m.slice(0,kl),L?m.slice(kl):null)}
  const k=fit(X.symKey(p.key,p.kf),S.k);let iv=null,b=d;if(S.b&&p.mode!=='ECB'){if(p.ivf==='first'){iv=d.slice(0,S.b);b=d.slice(S.b)}else{const v=p.iv?X.symKey(p.iv,p.ivf||'hex'):new Uint8Array(0);iv=new Uint8Array(S.b);iv.set(v.subarray(0,S.b))}}return X.symRaw(p.alg,p.mode,b,k,iv)};
X.symEnc=(d,p)=>{const S=X.SYM[p.alg];if(p.kf==='pass'){const salt=X.wa2b(X.CJ().lib.WordArray.random(8)),kl=p.alg==='AES'?+(p.ks||32):p.alg==='Blowfish'?16:S.k?S.k[0]:16,L=S.b||(p.alg==='Rabbit'?8:0);const m=p.kdf==='pbkdf2'?pbk(p.key,salt,+(p.it||10000),kl+L):evp(p.kdf==='sha256'?'SHA256':'MD5',X.s2b(p.key),salt,kl+L);return Uint8Array.from([...X.s2b('Salted__'),...salt,...X.symRaw(p.alg,p.mode,d,m.slice(0,kl),L?m.slice(kl):null,true)])}
  const k=fit(X.symKey(p.key,p.kf),S.k);let iv=null,pre=[];if(S.b&&p.mode!=='ECB'){if(p.ivf==='first'){iv=X.wa2b(X.CJ().lib.WordArray.random(S.b));pre=[...iv]}else{iv=new Uint8Array(S.b);if(p.iv)iv.set(X.symKey(p.iv,p.ivf||'hex').subarray(0,S.b))}}return Uint8Array.from([...pre,...X.symRaw(p.alg,p.mode,d,k,iv,true)])};
const good=b=>{if(!b||b.length<2)return 0;const m=X.magicOf(b);let s=m&&!/BMP|MP3|EXE|ICO/.test(m.n)?40:0;const t=X.utf8(b);let c=0;for(const x of b)if(x>=32&&x<127||x===10||x===13||x===9)c++;const pr=c/b.length;if(t!==null&&!/[\0-\x08\x0e-\x1f]/.test(t))s=Math.max(s,Math.min(60,b.length*(pr>.95?1.2:2)));else if(pr>.93)s=Math.max(s,b.length*.6);return s};
X.goodBytes=good;
// Перебор способов: какой шифр, режим и вид ключа дают читаемый текст
X.symTry=(d,key,iv)=>{const out=[],seen=new Set(),add=(p,l)=>{let r;try{r=X.symDec(d,p)}catch(e){return}const s=good(r);if(s<6)return;const k=X.hex(r.slice(0,40));if(seen.has(k))return;seen.add(k);out.push({p,l,d:r,s})};
  const kf=[['text','ключ как есть'],['md5','ключ = MD5(пароль)'],['sha256','ключ = SHA-256(пароль)']],h=key.replace(/[\s:]/g,'');if(/^([0-9a-f]{2}){5,}$/i.test(h))kf.push(['hex','ключ в hex']);if(/^[A-Za-z0-9+/_-]{10,}={0,2}$/.test(h))kf.push(['b64','ключ в Base64']);
  const ivs=[['zero',{}, 'IV из нулей'],['first',{ivf:'first'},'IV в начале данных']];if(iv){const z=iv.replace(/[\s:]/g,'');if(/^([0-9a-f]{2})+$/i.test(z))ivs.push(['u',{iv:z,ivf:'hex'},'ваш IV в hex']);ivs.push(['t',{iv,ivf:'text'},'ваш IV текстом'])}ivs.push(['k',{iv:key,ivf:'text'},'IV = ключ']);
  for(const alg in X.SYM){const S=X.SYM[alg];for(const kdf of['md5','sha256',...(saltedOf(d)?['pbkdf2']:[])])for(const m of S.b?['CBC','ECB','CTR']:['CBC'])for(const ks of alg==='AES'?[32,16,24]:[0])add({alg,mode:m,kf:'pass',kdf,ks,key},`${S.n}${ks?'-'+ks*8:''}${S.b?', '+m:''}, пароль OpenSSL (${kdf==='pbkdf2'?'PBKDF2':kdf.toUpperCase()})`);if(saltedOf(d))continue;
    for(const[f,fl]of kf)for(const m of S.b?X.SMODE:['CBC']){if(S.b&&/CBC|ECB/.test(m)&&d.length%S.b)continue;for(const[,q,ql]of m==='ECB'||!S.b?[['',{},'']]:ivs)add({alg,mode:m,kf:f,key,...q},`${S.n}${S.b?', '+m:''}, ${fl}${ql?', '+ql:''}`)}}
  return out.sort((a,b)=>b.s-a.s).slice(0,12)};

/* ---------- хеши ---------- */
X.md4=b=>{const n=b.length,N=((n+8>>6)+1)*16,w=new Int32Array(N);for(let i=0;i<n;i++)w[i>>2]|=b[i]<<(i%4*8);w[n>>2]|=0x80<<(n%4*8);w[N-2]=n*8;let a=0x67452301,c=-1732584194,d=0x10325476,B=-271733879;const r=(x,s)=>x<<s|x>>>32-s;for(let o=0;o<N;o+=16){const s=[a,B,c,d];let q=[a,B,c,d];const st=(f,k,i,sh)=>{const t=r(q[0]+f(q[1],q[2],q[3])+w[o+i]+k|0,sh);q=[q[3],t,q[1],q[2]]};const F1=(x,y,z)=>x&y|~x&z,G=(x,y,z)=>x&y|x&z|y&z,H=(x,y,z)=>x^y^z;for(let i=0;i<16;i++)st(F1,0,i,[3,7,11,19][i%4]);for(let i=0;i<16;i++)st(G,0x5a827999,(i%4)*4+(i>>2),[3,5,9,13][i%4]);const O=[0,8,4,12,2,10,6,14,1,9,5,13,3,11,7,15];for(let i=0;i<16;i++)st(H,0x6ed9eba1,O[i],[3,9,11,15][i%4]);a=s[0]+q[0]|0;B=s[1]+q[1]|0;c=s[2]+q[2]|0;d=s[3]+q[3]|0}const R=new Uint8Array(16);[a,B,c,d].forEach((v,i)=>{for(let k=0;k<4;k++)R[i*4+k]=v>>>(k*8)});return R};
X.keccak=(b,bits,pad=6)=>{const M=(1n<<64n)-1n,rot=(x,n)=>n?((x<<BigInt(n))|(x>>BigInt(64-n)))&M:x,rate=200-bits/4,s=Array(25).fill(0n),q=new Uint8Array((Math.floor(b.length/rate)+1)*rate);q.set(b);q[b.length]^=pad;q[q.length-1]^=0x80;
  const f=()=>{let R=1;for(let n=0;n<24;n++){const C=[0,1,2,3,4].map(x=>s[x]^s[x+5]^s[x+10]^s[x+15]^s[x+20]);for(let x=0;x<5;x++){const d=C[(x+4)%5]^rot(C[(x+1)%5],1);for(let y=0;y<25;y+=5)s[x+y]^=d}let x=1,y=0,c=s[1];for(let t=0;t<24;t++){const Y=(2*x+3*y)%5;x=y;y=Y;const p=s[x+5*y];s[x+5*y]=rot(c,(t+1)*(t+2)/2%64);c=p}for(let y=0;y<25;y+=5){const r=s.slice(y,y+5);for(let x=0;x<5;x++)s[x+y]=r[x]^(~r[(x+1)%5]&M&r[(x+2)%5])}for(let j=0;j<7;j++){R=(R<<1^(R>>7)*0x71)%256;if(R&2)s[0]^=1n<<((1n<<BigInt(j))-1n)}}};
  for(let o=0;o<q.length;o+=rate){for(let i=0;i<rate/8;i++){let v=0n;for(let k=7;k>=0;k--)v=v<<8n|BigInt(q[o+i*8+k]);s[i]^=v}f()}const r=new Uint8Array(bits/8);for(let i=0;i<r.length;i++)r[i]=Number(s[i>>3]>>BigInt(i%8*8)&255n);return r};
const shaPad=b=>{const n=b.length,N=((n+8>>6)+1)*16,w=new Int32Array(N);for(let i=0;i<n;i++)w[i>>2]|=b[i]<<(24-i%4*8);w[n>>2]|=0x80<<(24-n%4*8);w[N-1]=n*8;w[N-2]=n/536870912|0;return w},be=a=>{const r=new Uint8Array(a.length*4);a.forEach((v,i)=>{r[i*4]=v>>>24;r[i*4+1]=v>>>16;r[i*4+2]=v>>>8;r[i*4+3]=v});return r};
const w80=new Int32Array(80);X.sha1=b=>{const m=shaPad(b),h=[0x67452301,-271733879,-1732584194,0x10325476,-1009589776];for(let o=0;o<m.length;o+=16){for(let i=0;i<16;i++)w80[i]=m[o+i];for(let i=16;i<80;i++){const x=w80[i-3]^w80[i-8]^w80[i-14]^w80[i-16];w80[i]=x<<1|x>>>31}let[a,q,c,d,e]=h;for(let i=0;i<80;i++){const t=(a<<5|a>>>27)+e+w80[i]+(i<20?(q&c|~q&d)+0x5a827999:i<40?(q^c^d)+0x6ed9eba1:i<60?(q&c|q&d|c&d)+0x8f1bbcdc:(q^c^d)+0xca62c1d6)|0;e=d;d=c;c=q<<30|q>>>2;q=a;a=t}h[0]=h[0]+a|0;h[1]=h[1]+q|0;h[2]=h[2]+c|0;h[3]=h[3]+d|0;h[4]=h[4]+e|0}return be(h)};
const K2=new Int32Array(64),H2=[];{let c=0;for(let n=2;c<64;n++){let p=true;for(let i=2;i*i<=n;i++)if(n%i===0){p=false;break}if(!p)continue;if(c<8)H2.push((Math.sqrt(n)%1)*4294967296|0);K2[c++]=(Math.cbrt(n)%1)*4294967296|0}}
const w64=new Int32Array(64);X.sha256=b=>{const m=shaPad(b),h=H2.slice();for(let o=0;o<m.length;o+=16){for(let i=0;i<16;i++)w64[i]=m[o+i];for(let i=16;i<64;i++){const x=w64[i-15],y=w64[i-2];w64[i]=((x>>>7|x<<25)^(x>>>18|x<<14)^x>>>3)+w64[i-7]+((y>>>17|y<<15)^(y>>>19|y<<13)^y>>>10)+w64[i-16]|0}let[a,q,c,d,e,f,g,z]=h;for(let i=0;i<64;i++){const t=z+((e>>>6|e<<26)^(e>>>11|e<<21)^(e>>>25|e<<7))+(e&f^~e&g)+K2[i]+w64[i]|0,u=((a>>>2|a<<30)^(a>>>13|a<<19)^(a>>>22|a<<10))+(a&q^a&c^q&c)|0;z=g;g=f;f=e;e=d+t|0;d=c;c=q;q=a;a=t+u|0}h[0]=h[0]+a|0;h[1]=h[1]+q|0;h[2]=h[2]+c|0;h[3]=h[3]+d|0;h[4]=h[4]+e|0;h[5]=h[5]+f|0;h[6]=h[6]+g|0;h[7]=h[7]+z|0}return be(h)};
const n4=v=>Uint8Array.from([v>>>24,v>>>16&255,v>>>8&255,v&255]),cj=n=>b=>un(X.CJ()[n](W(b)));
X.HASH={MD5:X.md5,'SHA-1':X.sha1,'SHA-256':X.sha256,'SHA-512':cj('SHA512'),'SHA-224':cj('SHA224'),'SHA-384':cj('SHA384'),'SHA3-256':b=>X.keccak(b,256),'SHA3-512':b=>X.keccak(b,512),'SHA3-224':b=>X.keccak(b,224),'SHA3-384':b=>X.keccak(b,384),'Keccak-256':b=>X.keccak(b,256,1),'RIPEMD-160':cj('RIPEMD160'),MD4:X.md4,NTLM:b=>{const s=X.utf8(b)??X.bytes2lat(b),r=new Uint8Array(s.length*2);for(let i=0;i<s.length;i++){r[i*2]=s.charCodeAt(i);r[i*2+1]=s.charCodeAt(i)>>8}return X.md4(r)},CRC32:b=>n4(X.crc32(b)),Adler32:b=>{let a=1,c=0;for(const x of b){a=(a+x)%65521;c=(c+a)%65521}return n4((c<<16|a)>>>0)},'FNV-1a 32':b=>{let h=0x811c9dc5;for(const x of b)h=Math.imul(h^x,0x01000193);return n4(h>>>0)},djb2:b=>{let h=5381;for(const x of b)h=Math.imul(h,33)+x|0;return n4(h>>>0)},'MySQL 5':b=>X.sha1(X.sha1(b)),'MD5(MD5)':b=>X.md5(X.s2b(X.hex(X.md5(b)))),'SHA-1(MD5)':b=>X.sha1(X.s2b(X.hex(X.md5(b))))};
const HL={4:['CRC32','Adler32','FNV-1a 32','djb2'],16:['MD5','NTLM','MD4','MD5(MD5)'],20:['SHA-1','RIPEMD-160','MySQL 5','SHA-1(MD5)'],28:['SHA-224','SHA3-224'],32:['SHA-256','SHA3-256','Keccak-256'],48:['SHA-384','SHA3-384'],64:['SHA-512','SHA3-512']};
X.hashId=s=>{s=s.trim();const P=[[/^\$1\$/,'md5crypt (пароли Linux, старые)'],[/^\$2[abxy]\$/,'bcrypt'],[/^\$5\$/,'sha256crypt (пароли Linux)'],[/^\$6\$/,'sha512crypt (пароли Linux)'],[/^\$y\$/,'yescrypt (пароли Linux)'],[/^\$argon2/,'Argon2'],[/^\$P\$|^\$H\$/,'phpass (WordPress, phpBB)'],[/^\$apr1\$/,'Apache MD5'],[/^pbkdf2/,'PBKDF2 (Django)'],[/^scrypt|^\$7\$/,'scrypt']];for(const[r,n]of P)if(r.test(s))return{slow:n,algs:[],b:null};let h=s.replace(/^\*(?=[0-9a-f]{40}$)/i,'').replace(/^0x/i,'').replace(/[\s:-]/g,''),b=null;if(/^([0-9a-f]{2})+$/i.test(h))b=X.unhex(h);else if(/^[A-Za-z0-9+/]+={0,2}$/.test(h)&&h.length%4===0){try{b=X.b64d(h)}catch(e){}}if(!b||!HL[b.length])return null;return{b,algs:HL[b.length]}};
// Кандидаты для словарного подбора: сначала ключи и слова с вариантами, потом числа
X.candidates=function*(o={}){const seen=new Set(),mk=function*(w){const c=w[0]?.toUpperCase()+w.slice(1);for(const x of[w,c,w.toUpperCase()])if(!seen.has(x)){seen.add(x);yield x}};for(const w of o.keys||[]){yield w;yield*mk(w.toLowerCase())}for(const w of X.MYKEYS||[])yield*mk(String(w).toLowerCase());
  const L=l=>{const m=X.lm(l).words;return Array.isArray(m)?m:[...m.keys()]},ws=[...L('en'),...L('ru')];const fix=w=>typeof w==='string'?w.toLowerCase():w[0].toLowerCase();for(const w of ws)yield*mk(fix(w));if(o.num!==false)for(let i=0;i<=(o.max||1e6);i++)yield String(i);if(o.deep)for(const s of['1','123','3301','2012','2013','2014','!','1!','12','7','01'])for(const w of ws){const x=fix(w);yield x+s;yield x[0].toUpperCase()+x.slice(1)+s}};
X.hashCrack=function*(target,o={}){const T=X.hex(target.b),A=(o.alg?[o.alg]:target.algs).map(a=>[a,X.HASH[a]]),L=target.b.length;let n=0;for(const algs of A.length>1?[A.slice(0,1),A.slice(1)]:[A]){for(const c of X.candidates(o)){for(const s of o.salt?[o.salt+c,c+o.salt]:[c]){const b=X.s2b(s);for(const[a,f]of algs){const h=f(b);let i=0;while(i<L&&h[i]===target.b[i])i++;if(i===L){yield{found:c,alg:a,n,salted:s!==c?s:null,T};return}}}if(++n%500===0)yield{n,c,alg:algs.map(a=>a[0]).join(', ')}}}yield{done:true,n}};

/* ---------- длинная арифметика и RSA ---------- */
const N=BigInt;const abs=a=>a<0n?-a:a;
X.pow=(b,e,m)=>{if(m===1n)return 0n;b=((b%m)+m)%m;let r=1n;while(e>0n){if(e&1n)r=r*b%m;b=b*b%m;e>>=1n}return r};
X.bgcd=(a,b)=>{a=abs(a);b=abs(b);while(b)[a,b]=[b,a%b];return a};
X.binv=(a,m)=>{let[r,s]=[((a%m)+m)%m,m],[x,y]=[1n,0n];while(s){const q=r/s;[r,s]=[s,r-q*s];[x,y]=[y,x-q*y]}return r===1n?((x%m)+m)%m:null};
X.bsqrt=n=>{if(n<2n)return n;let x=1n<<N((n.toString(2).length+1)>>1);for(;;){const y=(x+n/x)>>1n;if(y>=x)return x;x=y}};
X.broot=(n,k)=>{if(n<2n)return n;let lo=1n,hi=1n<<N(Math.ceil(n.toString(2).length/k)+1);const K=N(k);while(lo<hi){const m=(lo+hi+1n)>>1n;if(m**K<=n)lo=m;else hi=m-1n}return lo};
X.isPrime=n=>{if(n<2n)return false;for(const p of[2n,3n,5n,7n,11n,13n,17n,19n,23n,29n,31n,37n]){if(n===p)return true;if(n%p===0n)return false}let d=n-1n,s=0;while(!(d&1n)){d>>=1n;s++}const B=[2n,3n,5n,7n,11n,13n,17n,19n,23n,29n,31n,37n];if(n>1n<<81n)for(let i=0;i<8;i++)B.push(N(Math.floor(Math.random()*1e15))+41n);a:for(const a of B){let x=X.pow(a,d,n);if(x===1n||x===n-1n)continue;for(let i=1;i<s;i++){x=x*x%n;if(x===n-1n)continue a}return false}return true};
const rho=(n,ms)=>{const t0=Date.now();for(let c=1n;c<20n;c++){let y=2n,r=1,q=1n,g=1n,x=y,ys=y;while(g===1n){x=y;for(let i=0;i<r;i++)y=(y*y+c)%n;for(let k=0;k<r&&g===1n;k+=128){ys=y;for(let i=0;i<Math.min(128,r-k);i++){y=(y*y+c)%n;q=q*abs(x-y)%n}g=X.bgcd(q,n);if(Date.now()-t0>ms)return null}r*=2}if(g===n){do{ys=(ys*ys+c)%n;g=X.bgcd(abs(x-ys),n)}while(g===1n)}if(g!==n)return g}return null};
X.fermat=(n,its=2e5)=>{let a=X.bsqrt(n);if(a*a<n)a++;let b2=a*a-n;for(let i=0;i<its;i++){if((b2&15n)<10n){const s=X.bsqrt(b2);if(s*s===b2)return[a-s,a+s]}b2+=2n*a+1n;a++}return null};
let PL=null;const plist=()=>PL||(PL=(()=>{const m=2e6,s=new Uint8Array(m+1),r=[];for(let i=2;i<=m;i++){if(s[i])continue;r.push(i);for(let j=i*i;j<=m;j+=i)s[j]=1}return r})());
const pm1=(n,B,t0,ms)=>{let a=2n,i=0;for(const p of plist()){if(p>B)break;const e=Math.floor(Math.log(B)/Math.log(p));a=X.pow(a,N(p)**N(e),n);if(++i%200===0){const g=X.bgcd(a-1n,n);if(g>1n&&g<n)return g;if(Date.now()-t0>ms)return null}}const g=X.bgcd(a-1n,n);return g>1n&&g<n?g:null};
// Эллиптические кривые Монтгомери с параметром Суямы, две стадии
const curve=(n,sg,B1,B2)=>{const M=v=>{v%=n;return v<0n?v+n:v};const s=N(sg),u=M(s*s-5n),v=M(4n*s);let x=M(u*u%n*u),z=M(v*v%n*v);const den=M(4n*x*v),iv=X.binv(den,n);if(iv===null){const g=X.bgcd(den,n);return g>1n&&g<n?g:null}const t=M(v-u),A=M(M(t*t%n*t)*M(3n*u+v)%n*iv-2n);const i4=X.binv(4n,n),a24=M((A+2n)*i4);
  const dbl=(x,z)=>{const p=x+z,q=x-z,a=p*p%n,b=q*q%n,c=a-b;return[a*b%n,M(c*(b+a24*c%n))]},add=(x1,z1,x2,z2,xd,zd)=>{const a=(x1-z1)*(x2+z2)%n,b=(x1+z1)*(x2-z2)%n,p=a+b,q=a-b;return[M(p*p%n*zd),M(q*q%n*xd)]};
  const mul=(k,x,z)=>{let a=[x,z],b=dbl(x,z);const s=k.toString(2);for(let i=1;i<s.length;i++){const c=add(a[0],a[1],b[0],b[1],x,z);if(s[i]==='1'){b=dbl(b[0],b[1]);a=c}else{a=dbl(a[0],a[1]);b=c}}return a};
  const P=plist();let i=0;for(;P[i]<=B1;i++){let q=P[i];while(q*P[i]<=B1)q*=P[i];[x,z]=mul(q,x,z)}let g=X.bgcd(z,n);if(g>1n)return g<n?g:null;
  const D=210,J=[];for(let j=1;j<D/2;j+=1)if(X.gcd(j,D)===1)J.push(j);const Q=[null,[x,z]];Q[2]=dbl(x,z);for(let j=3;j<=D/2;j++)Q[j]=j%2?add(...Q[j-1],...Q[1],...Q[j-2]):dbl(...Q[j/2]);const G=mul(D,x,z);let m=Math.floor((B1+D/2)/D);let a=mul(m-1,x,z);let c0=mul((m-1)*D,x,z),c1=mul(m*D,x,z),acc=1n;const st=new Set();for(;m*D<B2;m++){for(const j of J)acc=acc*(c1[0]*Q[j][1]%n-Q[j][0]*c1[1]%n)%n;const c2=add(...c1,...G,...c0);c0=c1;c1=c2}g=X.bgcd(acc,n);return g>1n&&g<n?g:null};
X.ecm=(n,o={},tick)=>{const t0=Date.now(),ms=o.ms||6e4,D=n.toString().length;const plan=[[2000,1.5e5,25],[11000,1e6,90],[50000,4e6,300],[2.5e5,1.2e7,1e9]];let k=0;for(const[B1,B2,c]of plan)for(let i=0;i<c;i++){if(Date.now()-t0>ms)return null;if(tick)tick('Эллиптические кривые: '+(++k)+', граница '+B1,Math.min(.99,(Date.now()-t0)/ms));const g=curve(n,6+Math.floor((X.rnd||Math.random)()*2**40),B1,B2);if(g)return g}return null};
// Разложение на множители: {f:[[p,k]…],rest:[…]}
X.factor=(n,o={},tick)=>{const t0=Date.now(),ms=o.ms||6e4,f=new Map(),rest=[];const put=(p,k=1)=>f.set(p,(f.get(p)||0)+k);if(n<2n)return{f:[],rest:[]};for(const p of plist()){const P=N(p);if(P*P>n||p>(o.trial||2e5))break;while(n%P===0n){put(P);n/=P}}
  const go=n=>{if(n===1n)return;if(X.isPrime(n))return put(n);for(const k of[2,3,5,7]){const r=X.broot(n,k);if(r**N(k)===n){for(let i=0;i<k;i++)go(r);return}}const left=()=>ms-(Date.now()-t0);if(tick)tick('Разложение на множители',.05);let g=null;const fm=X.fermat(n,n>1n<<600n?3000:30000);if(fm&&fm[0]>1n)g=fm[0];if(!g&&left()>0)g=rho(n,Math.min(left(),n<1n<<80n?20000:1200));if(!g&&left()>0)g=pm1(n,1e5,Date.now(),Math.min(4000,left()));if(!g&&left()>0)g=X.ecm(n,{ms:left()},tick);if(!g||g===n){rest.push(n);return}go(g);go(n/g)};go(n);return{f:[...f].sort((a,b)=>a[0]<b[0]?-1:1),rest}};
X.wiener=(e,n)=>{let[a,b]=[e,n],k0=0n,k1=1n,d0=1n,d1=0n;for(let i=0;i<6000&&b;i++){const q=a/b;[a,b]=[b,a-q*b];[k0,k1]=[k1,q*k1+k0];[d0,d1]=[d1,q*d1+d0];const k=k1,d=d1;if(!k||(e*d-1n)%k)continue;const phi=(e*d-1n)/k,s=n-phi+1n,D=s*s-4n*n;if(D<0n)continue;const r=X.bsqrt(D);if(r*r===D&&!((s+r)&1n))return{d,p:(s+r)/2n,q:(s-r)/2n}}return null};
X.crt=(r,m)=>{let x=0n,M=1n;for(let i=0;i<r.length;i++){const v=X.binv(M,m[i]);if(v===null)return null;const t=((r[i]-x)%m[i]+m[i])%m[i]*v%m[i];x+=M*t;M*=m[i]}return[x,M]};
X.pnum=s=>{s=String(s).trim();const m=/^(0x)?([0-9a-f:\s_,]+)$/i.exec(s);if(!m)return null;const t=m[2].replace(/[:\s_,]/g,'');if(!t)return null;if(m[1]||/[a-f]/i.test(t)||/:/.test(s))return/^[0-9a-f]+$/i.test(t)?N('0x'+t):null;return N(t)};
const manyNums=s=>String(s||'').split(/[\s,;]+/).filter(Boolean).map(X.pnum).filter(x=>x!==null);
// Число как сообщение: байты в тексте, пары цифр 01..26, ASCII-коды подряд
X.numText=m=>{const r=[],h=m.toString(16),b=X.unhex(h.length%2?'0'+h:h),t=X.utf8(b);if(t!==null&&b.length&&!/[\0-\x08\x0e-\x1f\x7f]/.test(t))r.push(['байты',t]);let s=m.toString();if(m<1114112n&&m>=32n&&s.length>=2&&r.length===0)r.push(['символ',String.fromCodePoint(Number(m))]);
  for(const q of[s.length%2?'0'+s:s]){const p=q.match(/../g).map(Number);if(p.length>1&&p.every(x=>x>=1&&x<=26))r.push(['пары 01–26',p.map(x=>X.EN[x-1]).join('')]);if(p.length>1&&p.every(x=>x>=32&&x<=99)&&p.some(x=>x>=65))r.push(['коды ASCII',String.fromCharCode(...p)])}
  let i=0,a='';while(i<s.length){const k=s[i]==='1'?3:2,v=+s.slice(i,i+k);if(v<32||v>126||s.slice(i,i+k).length<k){a='';break}a+=String.fromCharCode(v);i+=k}if(a.length>1&&!r.some(x=>x[1]===a))r.push(['коды ASCII подряд',a]);return r};
// v: строки с полями n,e,d,p,q,phi,c,dp,dq,n2,c2,n3,c3,e2. Возвращает шаги и ответы
X.rsa=(v,o={},tick)=>{const g=k=>v[k]?X.pnum(v[k]):null,steps=[],ans=[],say=(a,b)=>steps.push([a,b===undefined?'':String(b)]);let n=g('n'),e=g('e'),d=g('d'),p=g('p'),q=g('q'),phi=g('phi'),dp=g('dp'),dq=g('dq');const cs=manyNums(v.c),n2=g('n2'),n3=g('n3'),c2=g('c2'),c3=g('c3'),e2=g('e2');if(e===null&&!d)e=65537n,say('e не задано, берём обычное',65537);
  const res=(m,how)=>{ans.push({how,m,t:X.numText(m)})};
  const all=(D,NN,how)=>{if(cs.length>1){const ms=cs.map(c=>X.pow(c,D,NN));const s=ms.map(m=>m<1114112n?String.fromCodePoint(Number(m)>=0xd800&&Number(m)<0xe000?63:Number(m)):'?').join(''),a=ms.every(m=>m>=1n&&m<=26n)?ms.map(m=>X.EN[Number(m)-1]).join(''):null,z=ms.every(m=>m>=0n&&m<=25n)?ms.map(m=>X.EN[Number(m)]).join(''):null,bb=ms.map(m=>X.numText(m).find(x=>x[0]==='байты')?.[1]??'').join('');ans.push({how,ms,t:[...(a?[['A=1…Z=26',a]]:[]),...(z?[['A=0…Z=25',z]]:[]),...(/[\0-\x1f?]/.test(s)?[]:[['коды символов',s]]),...(bb&&bb!==s?[['блоки',bb]]:[])]})}else if(cs.length)res(X.pow(cs[0],D,NN),how)};
  if(p&&!q&&n)q=n/p;if(q&&!p&&n)p=n/q;if(p&&q&&!n){n=p*q;say('n = p·q',n)}
  if(n&&d){all(d,n,'d уже известно');return{steps,ans}}
  if(n&&n2&&!p){const w=X.bgcd(n,n2);if(w>1n&&w<n){p=w;q=n/w;say('У двух n общий множитель',w)}}
  if(n&&e&&e2&&c2&&cs.length&&(!n2||n2===n)){const w=X.bgcd(e,e2);let[r0,r1,s0,s1]=[e,e2,1n,0n];while(r1){const k=r0/r1;[r0,r1]=[r1,r0-k*r1];[s0,s1]=[s1,s0-k*s1]}const t0=(r0-s0*e)/e2,pw=(c,x)=>{if(x<0n){const i=X.binv(c,n);return i===null?0n:X.pow(i,-x,n)}return X.pow(c,x,n)};let m=pw(cs[0],s0)*pw(c2,t0)%n;if(w>1n)m=X.broot(m,Number(w));res(m,'Одно сообщение, один n, два разных e: общий модуль')}
  if(n&&n2&&c2&&cs.length&&e&&e<20n&&!e2&&!p){const R=[cs[0],c2],M=[n,n2];if(n3&&c3){R.push(c3);M.push(n3)}const z=X.crt(R,M);if(z){const m=X.broot(z[0],Number(e));if(m**e===z[0])res(m,'Одно сообщение нескольким получателям при малом e (атака Хастада)')}}
  if(cs.length&&e&&e<=64n&&n&&!p){for(let k=0n;k<2000n;k++){const x=cs[0]+k*n,m=X.broot(x,Number(e));if(m**e===x){if(cs.length>1){all2(e);break}res(m,`Малое e: просто корень степени ${e}${k?`, с добавкой ${k}·n`:''}`);break}}}
  function all2(){}
  if(n&&e&&!p&&!phi){const w=X.wiener(e,n);if(w){p=w.p;q=w.q;say('Слишком маленькое d, атака Винера',w.d)}}
  if(n&&e&&dp&&!p){for(let k=1n;k<200000n&&k<=e;k++){const t=e*dp-1n;if(t%k===0n){const P=t/k+1n;if(P>1n&&n%P===0n){p=P;q=n/P;say('p найдено по dp',p);break}}}}
  if(n&&!p&&!phi&&!ans.length){if(tick)tick('Раскладываем n',.02);const f=X.factor(n,{ms:o.ms||45e3},tick);if(!f.rest.length){say('n = '+f.f.map(([a,k])=>a+(k>1?'^'+k:'')).join(' · '));phi=f.f.reduce((s,[a,k])=>s*(a-1n)*a**N(k-1),1n)}else say('Разложить n не удалось',f.f.length?'найдены только малые множители: '+f.f.map(x=>x[0]).join(', '):`${n.toString().length} цифр. Проверьте число на factordb.com: там собраны известные разложения`)}
  if(p&&q){say('p',p);say('q',q);if(!X.isPrime(p)||!X.isPrime(q))say('Внимание','p или q не простое, φ может быть неверным');phi=p===q?p*(p-1n):(p-1n)*(q-1n)}
  if(phi&&e){say('φ(n)',phi);d=X.binv(e,phi);if(d===null){const w=X.bgcd(e,phi);say('e и φ(n) не взаимно просты',`общий делитель ${w}`);const d1=X.binv(e/w,phi);if(d1!==null&&cs.length&&n){for(const c of cs.slice(0,1)){const m=X.pow(c,d1,n),r=X.broot(m,Number(w));if(r**w===m)res(r,'Через общий делитель и корень')}}}else{say('d',d);if(n)all(d,n,'Обычная расшифровка')}}
  return{steps,ans,d,p,q}};
X.dlog=(g,h,p,max=4e6)=>{const m=N(Math.min(max,Number(X.bsqrt(p))+1)),T=new Map();let x=1n;for(let i=0n;i<m;i++){if(!T.has(x))T.set(x,i);x=x*g%p}const f=X.binv(X.pow(g,m,p),p);if(f===null)return null;let y=h%p;for(let j=0n;j<m;j++){const i=T.get(y);if(i!==undefined)return j*m+i;y=y*f%p}return null};
// Свойства числа для вкладки «Числа»
X.numInfo=(n,o={},tick)=>{const r=[],neg=n<0n;n=abs(n);const s=n.toString();r.push(['Цифр',s.length]);const pr=X.isPrime(n);r.push(['Простое',pr?'да':'нет']);const rv=N([...s].reverse().join(''));if(s.length>1){if(rv===n)r.push(['Палиндром','да, читается одинаково с обеих сторон']);else if(pr&&X.isPrime(rv))r.push(['Эмирп',`да: задом наперёд ${rv} тоже простое`]);else r.push(['Задом наперёд',rv+(X.isPrime(rv)?' (простое)':'')])}
  if(n<=2000000n){const P=plist(),k=Number(n);if(pr){let a=0,b=P.length;while(a<b){const m=a+b>>1;P[m]<k?a=m+1:b=m}r.push(['Номер среди простых',a+1])}else if(k>1){let a=0,b=P.length;while(a<b){const m=a+b>>1;P[m]<k?a=m+1:b=m}r.push(['Соседние простые',`${P[a-1]} и ${P[a]??'…'}`])}if(k>0&&k<=P.length)r.push([`Простое номер ${k}`,P[k-1]])}
  if(!pr&&n>1n){const f=X.factor(n,{ms:o.ms||15e3},tick);r.push(['Множители',f.f.map(([p,k])=>p+(k>1?'^'+k:'')).join(' · ')+(f.rest.length?' · остаток без разложения '+f.rest.join(' · '):'')]);if(!f.rest.length){r.push(['Функция Эйлера φ',f.f.reduce((a,[p,k])=>a*(p-1n)*p**N(k-1),1n)]);let D=[1n];if(f.f.reduce((a,x)=>a*(x[1]+1),1)<=200){for(const[p,k]of f.f){const E=[];for(const d of D){let t=d;for(let i=0;i<=k;i++){E.push(t);t*=p}}D=E}D.sort((a,b)=>a<b?-1:1);r.push(['Делители',D.join(' ')]);const S=D.reduce((a,b)=>a+b,0n);if(S===2n*n)r.push(['Совершенное','да'])}}}else if(pr)r.push(['Функция Эйлера φ',n-1n]);
  const q=X.bsqrt(n);if(q*q===n&&n>1n)r.push(['Квадрат числа',q]);const c=X.broot(n,3);if(c**3n===n&&n>1n)r.push(['Куб числа',c]);const t=X.bsqrt(8n*n+1n);if(t*t===8n*n+1n&&n>0n)r.push(['Треугольное',`да, номер ${(t-1n)/2n}`]);let[a,b,i]=[0n,1n,0];while(a<n&&i<5000){[a,b]=[b,a+b];i++}if(a===n&&n>1n)r.push(['Число Фибоначчи',`да, номер ${i}`]);if(n>0n&&!(n&(n-1n)))r.push(['Степень двойки','2^'+(n.toString(2).length-1)]);
  r.push(['Сумма цифр',[...s].reduce((a,b)=>a+ +b,0)]);for(const[bs,nm]of[[2,'Двоичная'],[8,'Восьмеричная'],[16,'Шестнадцатеричная'],[29,'По основанию 29'],[36,'По основанию 36'],[60,'По основанию 60']])if(s.length<=80)r.push([nm,bs===60?(()=>{let x=n,o=[];do{o.unshift(x%60n);x/=60n}while(x);return o.join(':')})():n.toString(bs)]);if(n>0n&&n<4000n)r.push(['Римскими',X.run('roman',s,{},'enc')]);for(const[l,x]of X.numText(n))r.push(['Как текст, '+l,x]);if(n>1e8&&n<5e9)r.push(['Как время Unix',new Date(Number(n)*1000).toISOString().replace('T',' ').slice(0,19)+' UTC']);if(n<=4294967295n&&n>16777215n)r.push(['Как IP-адрес',[24,16,8,0].map(k=>Number(n>>N(k)&255n)).join('.')]);if(neg)r.unshift(['Знак','минус отброшен']);return r.map(x=>[x[0],String(x[1])])};
// Магический квадрат: сетка чисел
X.magicCheck=g=>{const n=g.length;if(!n||g.some(r=>r.length!==n))return null;const s=a=>a.reduce((x,y)=>x+y,0),R=g.map(s),C=g.map((_,i)=>s(g.map(r=>r[i]))),d1=s(g.map((r,i)=>r[i])),d2=s(g.map((r,i)=>r[n-1-i]));return{R,C,d1,d2,ok:[...R,...C,d1,d2].every(x=>x===R[0])}};

/* ---------- PGP ---------- */
const PG=()=>{if(!globalThis.openpgp)throw Error('Модуль PGP ещё не загрузился');return globalThis.openpgp};
const cfg=o=>({rejectHashAlgorithms:new Set(),rejectMessageHashAlgorithms:new Set(),rejectPublicKeyAlgorithms:new Set(),rejectCurves:new Set(),minRSABits:512,allowUnauthenticatedMessages:true,allowInsecureDecryptionWithSigningKeys:true,allowInsecureVerificationWithReformattedKeys:true});
const fp=s=>s.toUpperCase().replace(/(.{4})(?=.)/g,'$1 ');
X.pgp=async(msg,keyText,pass)=>{const P=PG(),config=cfg(P),out={rows:[],text:null};const keys=[],priv=[];for(const a of(keyText||'').match(/-----BEGIN PGP (PUBLIC|PRIVATE) KEY BLOCK-----[\s\S]*?-----END PGP \1 KEY BLOCK-----/g)||[]){if(/PRIVATE/.test(a)){let k=await P.readPrivateKey({armoredKey:a,config});if(!k.isDecrypted()){if(!pass)throw Error('Закрытый ключ под паролем: впишите пароль');k=await P.decryptKey({privateKey:k,passphrase:pass,config})}priv.push(k);keys.push(k.toPublic())}else keys.push(...await P.readKeys({armoredKeys:a,config}))}
  for(const k of keys){let id='';try{id=k.getUserIDs().join('; ')}catch(e){}out.rows.push(['Ключ',`${id||'без имени'}, создан ${k.getCreationTime().toISOString().slice(0,10)}`],['Отпечаток',fp(k.getFingerprint())])}
  const vs=async L=>{for(const s of L||[]){let ok=false,why='';try{await s.verified;ok=true}catch(e){why=e.message}const id=s.keyID.toHex(),k=keys.find(k=>k.getKeys(s.keyID).length);let when='';try{when=(await s.signature).packets[0].created.toISOString().replace('T',' ').slice(0,19)+' UTC'}catch(e){}out.sig=ok?'ok':k?'bad':'nokey';out.rows.push(['Подпись',ok?'верна':k?'НЕ верна: текст изменён или подписан другим ключом':'ключа для проверки нет, вставьте открытый ключ автора'],['Кто подписал','ключ '+id.toUpperCase()+(when?', '+when:'')]);if(!ok&&k)out.rows.push(['Причина',why])}};
  const now=null;if(/BEGIN PGP SIGNED MESSAGE/.test(msg)){const m=await P.readCleartextMessage({cleartextMessage:msg.slice(msg.indexOf('-----BEGIN PGP SIGNED')),config});const r=await P.verify({message:m,verificationKeys:keys,date:now,config});out.text=r.data;await vs(r.signatures)}
  else if(/BEGIN PGP MESSAGE/.test(msg)){const m=await P.readMessage({armoredMessage:msg.slice(msg.indexOf('-----BEGIN PGP MESSAGE')),config}),ids=m.getEncryptionKeyIDs().map(x=>x.toHex().toUpperCase());if(ids.length)out.rows.push(['Зашифровано для ключа',ids.join(', ')]);const enc=m.packets.some(p=>[1,3,9,18].includes(p.constructor.tag));if(enc){if(!pass&&!priv.length){out.rows.push(['Нужно',ids.length?'закрытый ключ получателя: без него сообщение не открыть':'пароль сообщения']);return out}const r=await P.decrypt({message:m,...(priv.length?{decryptionKeys:priv}:{}),...(pass&&!ids.length||!priv.length?{passwords:[pass]}:{}),verificationKeys:keys,date:now,config,format:'binary'});out.bytes=r.data;out.text=X.utf8(r.data);await vs(r.signatures)}else{const r=await P.verify({message:m,verificationKeys:keys,date:now,config,format:'binary'});out.bytes=r.data;out.text=X.utf8(r.data);await vs(r.signatures)}}
  else if(/BEGIN PGP PUBLIC KEY|BEGIN PGP PRIVATE KEY/.test(msg)&&!keyText)return X.pgp('',msg,pass);
  else if(/BEGIN PGP SIGNATURE/.test(msg)){const s=await P.readSignature({armoredSignature:msg.slice(msg.indexOf('-----BEGIN PGP SIGNATURE')),config});for(const p of s.packets)out.rows.push(['Отдельная подпись',`ключ ${p.issuerKeyID.toHex().toUpperCase()}, ${p.created.toISOString().slice(0,10)}`])}
  else if(msg.trim())throw Error('Не вижу сообщения PGP. Оно начинается со строки «-----BEGIN PGP …»');return out};
X.CICADA_KEY=`-----BEGIN PGP PUBLIC KEY BLOCK-----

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
=DmIH
-----END PGP PUBLIC KEY BLOCK-----`;
};(globalThis.__ENG=globalThis.__ENG||[]).push(F);F(globalThis.X=globalThis.X||{});})();
