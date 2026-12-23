// Взлом по методам. node test/crack.test.js [p|s|d|x|g|h]: перестановки, квадраты, словарь, XOR и машины, руны и склейка, омофоны
// Поиск случайный: двойной квадрат на 375 буквах находится примерно в трёх попытках из восьми, поэтому у него своё зерно
'use strict';
for(const f of['lang','core','codes','ciphers','solve'])require('../js/'+f+'.js');
const X=globalThis.X,w=process.argv[2];let ok=0,bad=0;const e=(id,t,p)=>X.run(id,t,p,'enc'),bool=(n,v)=>v?ok++:(bad++,console.log('НЕТ',n));
const EN1='THE PRIMES ARE SACRED THE TOTIENT FUNCTION IS SACRED ALL THINGS SHOULD BE ENCRYPTED KNOW THIS AND FOLLOW THE PATH THAT LEADS TO THE TRUTH WE ARE LOOKING FOR HIGHLY INTELLIGENT INDIVIDUALS TO FIND THEM WE HAVE DEVISED A TEST THERE IS A MESSAGE HIDDEN IN THIS IMAGE FIND IT AND IT WILL LEAD YOU ON THE ROAD TO FINDING US';
const RU1='Однажды весною, в час небывало жаркого заката, в Москве, на Патриарших прудах, появились два гражданина. Первый из них, одетый в летнюю серенькую пару, был маленького роста, упитан, лыс, свою приличную шляпу пирожком нес в руке, а на хорошо выбритом лице его помещались сверхъестественных размеров очки в черной роговой оправе.';
const only=(s,A)=>X.only(s.toUpperCase(),A),enL=only(EN1,X.EN),ruL=only(RU1,X.RU);
// ответ засчитан, если он стоит первым и совпал с исходным текстом больше чем на 90 %
const T=(n,f,want)=>{X.seed(X.sd||9);X.sd=0;const A=/[А-Я]/.test(want.toUpperCase())?X.RU:X.EN,nz=s=>only(s,A).replace(/Ё/g,'Е');let g='';try{g=nz(f()[0]?.t||'')}catch(x){return bool(n+': '+x.message,false)}
  const q=nz(want);let z=0;for(let i=0;i<q.length;i++)if(g[i]===q[i])z++;bool(n,z>q.length*.9)};
if(!w||w==='p'){T('routes rail',()=>X.crackRoutes(e('rail',enL,{k:5,off:2,kp:'let'})),enL);
T('route sp',()=>X.crackRoutes(e('route',enL.slice(0,240),{w:12,r:'sp',kp:'let'})),enL.slice(0,240));
T('column 7',()=>X.crackColumn(e('column',enL,{key:'CICADAS',kp:'let'})),enL);
T('column 11 ru',()=>X.crackColumn(e('column',ruL,{key:'РАСПИСАНИЕ',kp:'let'})),ruL);
T('column 15',()=>X.crackColumn(e('column',enL,{key:'INTERCONNECTION',kp:'let'})),enL);
T('block 9',()=>X.crackColumn(e('block',enL,{key:'INSTARSUN',kp:'let'})),enL);
T('grille',()=>X.crackColumn(e('grille',enL.slice(0,144),{n:6,d:'cw',h:'4 6 12 15 17 18 23 29 30'})),enL.slice(0,144));}
const nr=X.nrm(enL,X.SQ[5][1]);
if(!w||w==='s'){T('playfair',()=>X.crackSquare(e('playfair',EN1,{key:'CICADA'}),{type:'playfair'}),X.run('playfair',e('playfair',EN1,{key:'CICADA'}),{key:'CICADA'}));
T('bifid7',()=>X.crackSquare(e('bifid',EN1,{key:'CICADA',n:7}),{type:'bifid'}),nr);
T('bifid all',()=>X.crackSquare(e('bifid',EN1,{key:'CICADA',n:0}),{type:'bifid'}),nr);
T('foursq',()=>X.crackSquare(e('foursq',EN1+EN1.slice(20,140),{key:'CICADA',k2:'PRIMES'}),{type:'foursq'}),X.run('foursq',e('foursq',EN1+EN1.slice(20,140),{key:'CICADA',k2:'PRIMES'}),{key:'CICADA',k2:'PRIMES'}));
X.sd=4;T('twosq',()=>X.crackSquare(e('twosq',EN1+EN1.slice(20,140),{key:'CICADA',k2:'PRIMES'}),{type:'twosq'}),X.run('twosq',e('twosq',EN1+EN1.slice(20,140),{key:'CICADA',k2:'PRIMES'}),{key:'CICADA',k2:'PRIMES'}));}
if(!w||w==='d'){T('dict vig short',()=>X.crackDict(e('vig','MEET AT MIDNIGHT UNDER THE BRIDGE',{key:'LANTERN'})),'MEET AT MIDNIGHT UNDER THE BRIDGE');
T('dict keysub ru',()=>X.crackDict(e('keysub','ВСТРЕЧАЕМСЯ НА СТАРОМ МОСТУ В ПОЛНОЧЬ',{key:'МОЛОКО'})),'ВСТРЕЧАЕМСЯ НА СТАРОМ МОСТУ В ПОЛНОЧЬ');
T('dict autokey',()=>X.crackDict(e('autokey','ATTACK THE EASTERN GATE',{key:'WINDOW',m:'p'})),'ATTACK THE EASTERN GATE');
T('dict column',()=>X.crackDict(e('column','THETREASUREISBURIEDUNDERTHEOLDOAKTREE',{key:'ORCHESTRA',kp:'let'})),'THETREASUREISBURIEDUNDERTHEOLDOAKTREE');
T('dict playfair',()=>X.crackDict(e('playfair','THETREASUREISBURIEDUNDERTHEOLDOAKTRE',{key:'ORCHESTRA'})),'THETREASUREISBURIEDUNDERTHEOLDOAKTRE');}
if(!w||w==='x'){const b=X.s2b(EN1.toLowerCase()),k=X.s2b('s3cr3t');T('xor',()=>X.crackXor(b.map((x,i)=>x^k[i%6])),EN1);
const b2=X.s2b(RU1);T('xor ru',()=>X.crackXor(b2.map((x,i)=>x^k[i%6])),RU1);T('xor1',()=>X.crackXor(X.s2b('hello world it is me').map(x=>x^0x5a)),'hello world it is me');
T('hill2',()=>X.crackHill(e('hill',EN1,{key:'HILL'})),enL);T('hill3',()=>X.crackHill(e('hill',EN1,{key:'GYBNQKURP'})),enL);
T('enigma',()=>X.crackEnigma(e('enigma',enL.slice(0,120),{r:'II IV I',ring:'ACF',pos:'QKD'})),enL.slice(0,120));}
if(!w||w==='g'){const t1='SOME WISDOM OF THE PRIMES ARE SACRED THE TOTIENT FUNCTION IS SACRED ALL THINGS SHOULD BE ENCRYPTED';const cmp=X.gout(X.g2i(t1),'lat');
T('gem dict',()=>X.crackGem(e('gemv',t1,{m:'vig',key:'INSTAR'})),cmp);T('gem period',()=>X.crackGem(e('gemv',EN1,{m:'vig',key:'5 11 2 28 14 7'})),X.gout(X.g2i(EN1),'lat'));
T('gem tot',()=>X.crackGem(e('gemv',t1,{m:'tot',skip:X.g2i(t1).filter(x=>typeof x==='number').map((x,i)=>x?0:i+1).filter(Boolean).join(' ')})),cmp);
T('morse glue',()=>X.crackGlue(X.run('morse','THE TREASURE IS UNDER THE BRIDGE',{lang:'en'},'enc').replace(/[ /]/g,'')),'THE TREASURE IS UNDER THE BRIDGE');
T('digits glue',()=>X.crackGlue([...'THETREASUREISUNDERTHEBRIDGE'].map(c=>X.EN.indexOf(c)+1).join('')),'THE TREASURE IS UNDER THE BRIDGE');
{const a=X.anagram('listen silver');bool('анаграмма',a.part.length>0);bool('анаграмма silent',X.anagram('listen').full.some(x=>/silent/i.test(x.t||x)));bool('маска',X.mask('1231').length>0&&X.mask('ц?к*').length>0)}
bool('подстановка слова',/LIBER|BERLI|IBERL|ERLIB|RLIBE/.test(JSON.stringify(X.crib(e('vig',EN1,{key:'LIBER'}),'SACRED'))));}
if(!w||w==='h'){let seed=7;const R=n=>{seed=(seed*1103515245+12345)&0x7fffffff;return Math.floor(seed/0x7fffffff*n)};const L=X.lm('en');const map={};let id=100;const txt=enL+EN1.slice(30,200).replace(/ /g,'');for(let i=0;i<26;i++){const k=Math.max(1,Math.round(L.u[i]*45));map[X.EN[i]]=Array.from({length:k},()=>id++)}const c=[...txt].map(ch=>map[ch][R(map[ch].length)]).join(' ');T('homo',()=>X.crackMono(c,{unit:'tok',l:'en'}),txt)}

console.log(`взлом ${w||'весь'}: верно ${ok}, ошибок ${bad}`);process.exitCode=bad?1:0;
