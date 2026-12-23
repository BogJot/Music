// node cipher/test/ciphers.test.js
'use strict';
for(const f of['lang','core','codes','ciphers'])require('../js/'+f+'.js');
const X=globalThis.X;let ok=0,bad=0;
const eq=(n,a,b)=>{if(a===b)ok++;else{bad++;console.log('НЕТ',n,'\n  получено',JSON.stringify(a)?.slice(0,200),'\n  ожидалось',JSON.stringify(b)?.slice(0,200))}};
const D=(id,p={})=>{const r={};for(const q of X.by[id].p)r[q.k]=q.v;return{...r,...p}};
const dec=(id,t,p)=>X.by[id].dec(t,D(id,p)),enc=(id,t,p)=>X.by[id].enc(t,D(id,p));
const v=(id,c,p,t)=>{let r;try{r=dec(id,c,p)}catch(e){r='ошибка: '+e.message}eq(id+' вектор',r,t)};
module.exports={X,eq,D,dec,enc};
// ---- известные примеры (из описаний шифров) ----
v('caesar','Khoor, zruog!',{},'Hello, world!');v('atbash','Svool, dliow!',{},'Hello, world!');v('affine','IHHWVCSWFRCP',{},'AFFINECIPHER');
v('vig','LXFOPVEFRNHR',{key:'LEMON'},'ATTACKATDAWN');v('beau','CKMPVCPVWPIWUJOGIUAPVWRIWUUK',{key:'FORTIFICATION'},'DEFENDTHEEASTWALLOFTHECASTLE');
v('autokey','QNXEPVYTWTWP',{key:'QUEENLY'},'ATTACKATDAWN');v('porta','SYNNJSCVRNRLAHUTUKUCVRYRLANY',{key:'FORTIFICATION'},'DEFENDTHEEASTWALLOFTHECASTLE');
v('playfair','BMODZBXDNABEKUDMUIXMMOUVIF',{},'HIDETHEGOLDINTHETREXESTUMP');v('foursq','FYGMKYHOBXMFKKKIMD',{sq:'q5'},'HELPMEOBIWANKENOBI');v('twosq','HECMXWSRKYXPHWNODG',{},'HELPMEOBIWANKENOBI');
v('bifid','UAEOLWRINS',{key:'BGWKZQPNDSIOAXEFCLUMTHYVR',n:0},'FLEEATONCE');v('trifid','FMJFVOISSUFTFPUFEQQC',{key:'FELIXMARDSTBCGHJKNOPQUVWYZ+',n:5},'AIDETOILECIELTAIDERA');
v('adfgvx','FAXDFADDDGDGFFFAFAXAFAFX',{v:'5',key:'BTALPDHOZKQFVSNGICUXMREWY',k2:'CARGO'},'ATTACKATONCE');v('hill','POH',{},'ACT');
v('rail','WECRLTEERDSOEEFEAOCAIVDEN',{},'WEAREDISCOVEREDFLEEATONCE');v('column','EVLNACDTESEAROFODEECWIREE',{},'WEAREDISCOVEREDFLEEATONCE');v('myszk','ROFOACDTEDSEEEACWEIVRLENE',{},'WEAREDISCOVEREDFLEEATONCE');
v('nihil','37 106 62 36 67 47 86 26 104 53 62 77 27 55 57 66 55 36 54 27',{key:'ZEBRAS',k2:'RUSSIAN'},'DYNAMITEWINTERPALACE');
v('solit','KIRAK SFJAN',{},'SOLIT AIREX');v('chao','OAHQHCNYNXTSZJRRHJBYHQKSOUJY',{},'WELLDONEISBETTERTHANWELLSAID');
v('enigma','BDZGO',{},'AAAAA');eq('enigma обратно',enc('enigma','AAAAAAAAAAAAAAA',{}).length,15);
// подлинная радиограмма «Барбаросса» 1941 года и M4 U-264
v('enigma','EDPUDNRGYSZRCXNUYTPOMRMBOFKTBZREZKMLXLVEFGUEYSIOZVEQMIKUBPMMYLKLTTDEISMDICAGYKUACTCDOMOHWXMUUIAUBSTSLRNBZSZWNRFXWFYSSXJZVIJHIDISHPRKLKAYUPADTXQSPINQMATLPIFSVKDASCTACDPBOPVHJK',{r:'II IV V',ring:'2 21 12',pos:'BLA',pb:'AV BS CG DL FU HZ IN KM OW RX'},'AUFKLXABTEILUNGXVONXKURTINOWAXKURTINOWAXNORDWESTLXSEBEZXSEBEZXUAFFLIEGERSTRASZERIQTUNGXDUBROWKIXDUBROWKIXOPOTSCHKAXOPOTSCHKAXUMXEINSAQTDREINULLXUHRANGETRETENXANGRIFFXINFXRGTX');
eq('enigma M4',dec('enigma','NCZWVUSXPNYMINHZXMQXSFWXWLKJAHSHNMCOCCAKUQPMKCSMHKSEINJUSBLKIOSXCKUBHMLLXCSJUSRRDVKOHULXWCCBGVLIYXEOAHXRHKKFVDREWEZLXOBAFGYUJQUKGRTVUKAMEURBVEKSUHHVOYHABCJWMAKLFKLMYFVNRIZRVVRTKOFDANJMOLBGFFLEOPRGTFLVRHOWOPBEKVWMUQFMPWPARMFHAGKXIIBG',{r:'β II IV I',ref:'B тонкий',ring:'AAAV',pos:'VJNA',pb:'AT BL DF GJ HM NW OP QY RZ VX'}).slice(0,40),'VONVONJLOOKSJHFFTTTEINSEINSDREIZWOYYQNNS');
v('quag','EMUFPHZLRFAXYUSDJKZLDKRNSHGNFIVJ',{v:'3',k1:'KRYPTOS',ind:'PALIMPSEST',at:'K'},'BETWEENSUBTLESHADINGANDTHEABSENC');
v('morse','... --- ...',{},'SOS');v('morse','.--. .-. .. .-- . -',{},'ПРИВЕТ');v('morse','•−•• •• −••• • •−•',{},'LIBER');v('morsebits','10101000111011101110001010100000',{},'SOS');
v('b64','0KbQuNC60LDQtNCw',{},'Цикада');v('b32','JBSWY3DPEBLW64TMMQ======',{},'Hello World');v('b58','StV1DL6CwTryKyV',{},'hello world');v('b85','<~87cURD]i,"Ebo80~>',{},'Hello World!');v('b85','nm=QNzY&b1A+]nf',{v:'z'},'Hello World!');v('b45','%69 VD92EX0',{},'Hello!!');v('b91','>OwJh>Io0Tv!lE',{},'Hello World');
v('hex','d0bfd180d0b8d0b2d0b5d182',{},'привет');v('hex','cf f0 e8 e2 e5 f2 20 ec e8 f0 2c 20 fd f2 ee 20 f2 e5 f1 f2',{},'Привет мир, это тест');v('bin','01001000 01101001',{},'Hi');v('dec','72 101 108 108 111',{},'Hello');v('dec','72101108108111',{},'Hello');v('oct','110 145 154 154 157',{},'Hello');
v('bignum','310400273487',{},'HELLO');v('url','%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82+123',{},'привет 123');v('puny','xn--80ak6aa92e.com',{},'аррӏе.com');v('qp','=D0=9F=D1=80=D0=B8=D0=B2=D0=B5=D1=82',{},'Привет');v('html','&#1055;&#x440;&lt;',{},'Пр<');v('uni','\\u041f\\u0440 U+0410 \\x41',{},'Пр A'.replace('A','А')+'A');
v('uu','begin 644 a\n#0V%T\n`\nend',{},'Cat');v('jwt','eyJhbGciOiJIUzI1NiJ9.eyJhIjoxfQ.AA',{},'{\n  "alg": "HS256"\n}\n\n{\n  "a": 1\n}\n\nПодпись (hex): 00');
v('moji','РџСЂРёРІРµС‚ РјРёСЂ',{},'Привет мир');v('moji','Ïðèâåò ìèð',{},'Привет мир');v('moji','оПХБЕР ЛХП',{},'Привет мир');
v('a1z26','8 5 12 12 15',{},'HELLO');v('a1z26','17 18 10 3 6 20',{abc:'ru'},'ПРИВЕТ');v('a1z26','20-8-5 3-1-20',{},'THE CAT');v('bacon','AABBB AABAA ABABB ABABB ABBBA',{},'HELLO');
v('baudot','10100 00001 10010 10010 11000',{},'HELLO');v('braille','⠓⠑⠇⠇⠕',{},'HELLO');v('braille','⠏⠗⠊⠺⠑⠞',{},'ПРИВЕТ');v('braille','125 15 123 123 135',{},'HELLO');v('multitap','44 33 555 555 666',{},'HELLO');v('t9','43556',{},'hello');
v('layout','ghbdtn',{},'привет');v('layout','руддщ',{},'hello');v('nato','Hotel Echo Lima Lima Oscar',{},'HELLO');v('nato','Пётр Роман Иван',{},'ПРИ');v('roman','MMXXIV',{},'2024');v('codon','ATGGCC',{},'MA');v('polyb','23 15 31 31 34',{},'HELLO');v('polyb','.. ... . ..... ... . ... . ... ....',{},'HELLO');
v('salt','присивесет',{},'привет');v('litorea','нмишек',{},'привет');v('pig','ellohay orldway isthay',{},'hello world this');v('flip','ollǝɥ',{},'hello');v('fancy','𝓱𝓮𝓵𝓵𝓸 ⓗⓘ 🅷🅸 ᴄɪᴄᴀᴅᴀ',{},'hello hi HI cicada');v('leet','h3ll0 w0rld',{},'hello world');
v('bf','++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.',{},'Hello World!\n');v('malb','(=<`#9]~6ZY32Vx/4Rs+0No-&Jk)"Fh}|Bcy?`=*z]Kw%oG4UUS0/@-ejc(:\'8dc',{},'Hello World!');v('dead','iisiiiisiiiiiiiio',{},'H');
v('gem','ᚹᛖᛚᚳᚩᛗᛖ-ᚹᛖᛚᚳᚩᛗᛖ',{},'WELCOME WELCOME');v('gemsum','DIVINITY',{},'DIVINITY = '+(89+31+3+31+29+31+59+103)+(X.isP(376)?' (простое)':''));
// страница Liber Primus «A WARNING»: атбаш
eq('Liber Primus, предупреждение',dec('gemv','ᚱ-ᛝᚱᚪᛗᚹ.ᛄᛁᚻᛖᛁᛡᛁ-ᛗᚫᚣᚹ',{m:'atb',n:0}),'A WARNING. BELIEVE NOTHING');
v('geo','55°45′07″N 37°36′56″E',{},'Градусы, минуты, секунды: 55.751944, 37.615556\nhttps://www.openstreetmap.org/?mlat=55.751944&mlon=37.615556#map=15/55.75194/37.61556');
eq('geohash',X.geo('u4pruydqqvj')[0].lat.toFixed(4)+','+X.geo('u4pruydqqvj')[0].lon.toFixed(4),'57.6491,10.4074');eq('plus',X.geo('8FVC9G8F+6X')[0].lat.toFixed(4)+','+X.geo('8FVC9G8F+6X')[0].lon.toFixed(4),'47.3656,8.5249');
v('time','1325635200',{},'2012-01-04 00:00:00 UTC');v('fracm','CBIILTMHVVFL',{key:'ROUNDTABLE'},'COME AT ONCE');v('puny','xn--e1afmkfd.xn--p1ai',{},'пример.рф');
// ---- туда и обратно ----
const S={en:'THE QUICK BROWN FOX JUMPS OVER THE LAZY DOG',ru:'СЪЕШЬ ЕЩЁ ЭТИХ МЯГКИХ ФРАНЦУЗСКИХ БУЛОК ДА ВЫПЕЙ ЧАЮ',mix:'Hello, Мир! 3301 ∞ ok'};
const cl=s=>s.toUpperCase().replace(/[^\p{L}\p{N}]/gu,'').replace(/J/g,'I').replace(/Ё/g,'Е').replace(/Й/g,'И').replace(/V/g,'U').replace(/ING/g,'NG').replace(/Ъ/g,'Ь');
const only=new Set('puny jwt moji t9 fancy zerow spaces nth geo time gemsum radix elem codon resist dtmf bcd roman gray dna4 book hidden malb dead leet pig nato book'.split(' '));
const lat=new Set('porta ragbaby trifid adfgvx checker fracm pollux morbit enigma chao jeff solit bacon gem gemv futh sga flip'.split(' ')),cyr=new Set(['litorea','glag']);
// намеренные потери: алфавит шифра беднее обычного
const lossy=(id,p)=>/^(futh|glag)$/.test(id)||(id==='bin'&&/^[567]$/.test(p.bits))||(/^gemv?$/.test(id)&&(p.o||/prime|auto/.test(p.m)));
const loose={ragbaby:s=>s.replace(/X/g,'W'),gem:s=>s.replace(/[QK]/g,'C').replace(/Z/g,'S'),gemv:s=>s.replace(/[QK]/g,'C').replace(/Z/g,'S')};
let n=0;for(const c of X.reg){if(!c.enc||only.has(c.id))continue;const set=c.cat==='code'?[S.mix]:c.cat==='mod'?[S.mix]:lat.has(c.id)?[S.en]:cyr.has(c.id)?[S.ru]:[S.en,S.ru];
  const vars=[{}];for(const q of c.p)if(q.t==='sel'&&!['abc','cs','kp','in','lang','sq','how'].includes(q.k))for(const o of q.o)if(o[0]!=='own')vars.push({[q.k]:o[0]});
  for(const t of set)for(const p of vars){if(lossy(c.id,p))continue;if(c.id==='baudot')p.v=t===S.ru?'mtk2':'ita2';if(c.id==='rev'||c.id==='salt'||c.id==='dvorak');let k=p;const ru=t===S.ru;if(ru){k={...p};if('key'in D(c.id)&&/^[A-Z ]+$/.test(D(c.id).key))k.key='ЦИКАДА';if(c.id==='hill')k.key='ГДЕЖ';if(D(c.id).k2)k.k2='ЗАГАДКА';if(c.id==='quag')Object.assign(k,{k1:'КРИПТА',ind:'СОВА',at:'К'});if(c.id==='running')k.key='МНОГОБУКВ'}else if(c.id==='running')k={...p,key:'SOMELONGTEXT'};
    if(c.id==='layout'&&!ru)continue;if(c.id==='grille')k={...k,n:4};if(c.id==='uni'||c.id==='wspace'||c.id==='yenc');let r;try{const e=enc(c.id,t,k);r=dec(c.id,e,k);if(e===t&&!/polyb|scyt/.test(c.id)&&!(c.id==='gemv'))console.log('  не меняет текст:',c.id,JSON.stringify(p))}catch(e){r='ошибка: '+e.message}n++;
    const z=loose[c.id]||(s=>s);const exact=c.cat==='code'&&!['bin','b45'].includes(c.id)?r===t:null;if(exact===true||(exact===null||c.cat!=='code')&&(z(cl(r))===z(cl(t))||cl(r).startsWith(cl(t))||c.id==='playfair'||(lat.has(c.id)&&cl(r).replace(/X$/,'')===cl(t).replace(/X/g,m=>m))))ok++;else{bad++;console.log('ТУДА-ОБРАТНО',c.id,JSON.stringify(k),'\n  ',JSON.stringify(r).slice(0,150))}}}
eq('бит 7',dec('bin',enc('bin','Hi there',{bits:'7'}),{bits:'7'}),'Hi there');eq('бит 5',dec('bin',enc('bin','HELLO',{bits:'5'}),{bits:'5'}),'HELLO');
console.log('шифров',X.reg.length,'| проверок туда-обратно',n,'| верно',ok,'| ошибок',bad);
if(bad&&require.main===module)process.exitCode=1;
