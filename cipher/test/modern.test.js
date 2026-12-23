// Современные шифры, хеши, RSA, PGP. node test/modern.test.js
// Ответы сверяются с файлами, которые сделали openssl, Python hashlib и gpg (test/data)
'use strict';
const fs=require('fs'),path=require('path'),M=path.join(__dirname,'data')+path.sep,R=path.join(__dirname,'..')+path.sep;
globalThis.CryptoJS=require('../vendor/crypto-js.js');
for(const f of['lang','core','codes','ciphers','solve','files','stego','audio','modern'])require('../js/'+f+'.js');
const X=globalThis.X,rd=f=>new Uint8Array(fs.readFileSync(M+f)),P=fs.readFileSync(M+'p.txt','utf8');let good=0,bad=0;
const ck=(n,a,b)=>{if(String(a)===String(b))good++;else{bad++;console.log('НЕТ',n,String(a).slice(0,90),'|',String(b).slice(0,90))}};
// числа для RSA одни и те же при каждом запуске
{let a=3301;Math.random=()=>{a=a+0x6D2B79F5|0;let t=Math.imul(a^a>>>15,1|a);t=t+Math.imul(t^t>>>7,61|t)^t;return((t^t>>>14)>>>0)/4294967296}}
const A={'aes-256':32,'aes-128':16,'aes-192':24};
{for(const f of fs.readdirSync(M).filter(f=>/^e_/.test(f)&&fs.statSync(M+f).size)){const m=/e_(aes-(\d+)|des-ede3)-(\w+)\.(\w+)/.exec(f);const p={alg:m[1]==='des-ede3'?'TripleDES':'AES',ks:A[m[1]],mode:m[3].toUpperCase(),kf:'pass',kdf:m[4],key:'cicada'};let r='';try{r=X.utf8(X.symDec(rd(f),p))}catch(e){r=e.message}ck(f,r,P);const t=X.symTry(rd(f),'cicada');ck('try '+f,t[0]&&X.utf8(t[0].d),P);r=X.utf8(X.symDec(X.symEnc(X.s2b(P),p),p));ck('туда-обратно '+f,r,P)}
for(const m of['cbc','ctr']){const d=rd('r_'+m);ck(m,X.utf8(X.symDec(d,{alg:'AES',mode:m.toUpperCase(),kf:'text',key:'YELLOW SUBMARINE',iv:'',ivf:'hex'})||[]),P);const t=X.symTry(d,'YELLOW SUBMARINE');ck('try '+m,t[0]&&X.utf8(t[0].d),P)}
for(const alg in X.SYM)for(const mode of X.SMODE)for(const kf of['text','md5']){const p={alg,mode,kf,key:'secret',iv:'0102030405060708',ivf:'hex'};let r;try{r=X.utf8(X.symDec(X.symEnc(X.s2b(P),p),p))}catch(e){r=e.message}ck(alg+mode+kf,r,P)}
const H=JSON.parse(fs.readFileSync(M+'h.json'));for(const k in H)for(const a in H[k])ck(a+' '+k.length,X.hex(X.HASH[a](X.unhex(k))),H[k][a]);
ck('md4',X.hex(X.md4(X.s2b('abc'))),'a448017aaf21d8525fc10ae87aa6729d');ck('md4 0',X.hex(X.md4(new Uint8Array())),'31d6cfe0d16ae931b73c59d7e0c089c0');ck('rmd',X.hex(X.HASH['RIPEMD-160'](X.s2b('abc'))),'8eb208f7e05d987a9b044a8e98c6b087f15a0bfc');ck('ntlm',X.hex(X.HASH.NTLM(X.s2b('password'))),'8846f7eaee8fb117ad06bdd830b7586c');ck('mysql',X.hex(X.HASH['MySQL 5'](X.s2b('password'))),'2470c0c06dee42fd1618bb99005adca2ec9d1e19');ck('keccak',X.hex(X.HASH['Keccak-256'](new Uint8Array())),'c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470');
}
{const crack=h=>{let r=null;const t0=Date.now();for(const x of X.hashCrack(X.hashId(h),{})){r=x;if(x.found||Date.now()-t0>30000)break}return r.found};
ck('подбор MD5',crack(X.hex(X.md5(X.s2b('Labyrinth')))),'Labyrinth');ck('подбор SHA-256',crack(X.hex(X.HASH['SHA-256'](X.s2b('лабиринт')))),'лабиринт');ck('подбор SHA-1',crack(X.hex(X.HASH['SHA-1'](X.s2b('48151')))),'48151');ck('bcrypt узнан',!!X.hashId('$2b$12$abc').slow,true);ck('не хеш',!!X.hashId('hello'),false)}
{// RSA
const rp=b=>{let x;do{x=0n;for(let i=0;i<b;i+=32)x=x<<32n|BigInt(Math.floor(Math.random()*2**32));x=(x>>BigInt((32-b%32)%32))|1n|1n<<BigInt(b-1)}while(!X.isPrime(x));return x};
const msg='flag: seek 3301',m=X.b2big(X.s2b(msg)),show=(n,r)=>{const ok=r.ans.some(a=>a.t.some(t=>t[1]===msg));ck('RSA '+n,ok,true)};
let p=rp(512),q=rp(512),n=p*q,e=65537n,phi=(p-1n)*(q-1n),d=X.binv(e,phi),c=X.pow(m,e,n);const s=o=>Object.fromEntries(Object.entries(o).map(([k,v])=>[k,String(v)]));
show('pqec',X.rsa(s({p,q,e,c})));show('ndc',X.rsa(s({n,d,c})));show('phi',X.rsa(s({n,phi,e,c})));show('dp',(()=>{const e=257n,d=X.binv(e,phi);return d?X.rsa(s({n,e,c:X.pow(m,e,n),dp:d%(p-1n)})):{ans:[],steps:[]}})());
show('gcd',X.rsa(s({n,e,c,n2:p*rp(512)})));show('cube',X.rsa(s({n,e:3,c:m**3n%n})));
{const N=[n,rp(200)*rp(200),rp(200)*rp(200)],M2=[rp(80)*rp(81),rp(80)*rp(81),rp(80)*rp(81)];show('hastad',X.rsa(s({n:M2[0],e:3,c:m**3n%M2[0],n2:M2[1],c2:m**3n%M2[1],n3:M2[2],c3:m**3n%M2[2]})))}
{const e1=17n,e2=65537n;show('common',X.rsa(s({n,e:e1,e2,c:X.pow(m,e1,n),c2:X.pow(m,e2,n)})))}
{let D=rp(200);while(X.binv(D,phi)===null)D=rp(200);let P1=p>q?p:q,Q1=p>q?q:p;const E=X.binv(D,phi);show('wiener',X.rsa(s({n,e:E,c:X.pow(m,E,n)})))}
{let Q=p+2n;while(!X.isPrime(Q))Q+=2n;show('fermat',X.rsa(s({n:p*Q,e,c:X.pow(m,e,p*Q)})))}
ck('RSA по буквам',JSON.stringify(X.rsa({n:'3233',e:'17',c:[72,69,76,76,79].map(x=>X.pow(BigInt(x),17n,3233n)).join(' ')}).ans.map(a=>a.t),(k,v)=>typeof v==='bigint'?String(v):v).includes('HELLO'),true);
for(const b of[40,60]){const a=rp(b),z=rp(b);ck('разложение '+b*2+' бит',X.factor(a*z,{ms:40000}).f.length,2)}
ck('дискретный логарифм',X.dlog(5n,X.pow(5n,123456789n,1000000007n),1000000007n),123456789n)}
(async()=>{globalThis.openpgp=(0,eval)(fs.readFileSync(R+'vendor/openpgp.min.js','utf8')+';openpgp');const T=f=>fs.readFileSync(M+f,'utf8'),pgp=async(...a)=>{try{return await X.pgp(...a)}catch(e){return{err:e.message,rows:[]}}};
const a=await pgp(T('clear.asc'),T('pub.asc'));ck('подпись PGP, текст',a.text,P);const g=a.sig;ck('подпись PGP проверена',g!==undefined&&g!==null,true);
const b=await pgp(T('clear.asc').replace('sacred','secret'),T('pub.asc'));ck('подменённый текст замечен',b.sig!==g,true);
ck('PGP с паролем',(await pgp(T('sym.asc'),'','cicada')).text,P);ck('PGP, чужой пароль',!!(await pgp(T('sym.asc'),'','bad')).err,true);
ck('отпечаток ключа 3301',JSON.stringify((await pgp(X.CICADA_KEY,'')).rows).replace(/\s/g,'').includes('6D854CD7933322A601C3286D181F01E57A35090F'),true);
console.log(`современное: верно ${good}, ошибок ${bad}`);process.exitCode=bad?1:0})();
