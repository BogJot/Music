// Авторазбор. node test/solve.test.js [часть] [всего]: части можно гонять рядом
'use strict';
for(const f of['lang','core','codes','ciphers','solve'])require('../js/'+f+'.js');
const X=globalThis.X,part=+(process.argv[2]||0),of=+(process.argv[3]||1);let ok=0,bad=0;
const EN1='THE PRIMES ARE SACRED THE TOTIENT FUNCTION IS SACRED ALL THINGS SHOULD BE ENCRYPTED KNOW THIS AND FOLLOW THE PATH THAT LEADS TO THE TRUTH WE ARE LOOKING FOR HIGHLY INTELLIGENT INDIVIDUALS TO FIND THEM WE HAVE DEVISED A TEST THERE IS A MESSAGE HIDDEN IN THIS IMAGE FIND IT AND IT WILL LEAD YOU ON THE ROAD TO FINDING US';
const RU1='Однажды весною, в час небывало жаркого заката, в Москве, на Патриарших прудах, появились два гражданина. Первый из них, одетый в летнюю серенькую пару, был маленького роста, упитан, лыс, свою приличную шляпу пирожком нес в руке, а на хорошо выбритом лице его помещались сверхъестественных размеров очки в черной роговой оправе.';
const only=(s,A)=>X.only(s.toUpperCase(),A),enL=only(EN1,X.EN),ruL=only(RU1,X.RU);
const no=(n,r)=>{bad++;console.log('НЕТ',n,(r&&r.res||[]).slice(0,3).map(x=>x.score.toFixed(1)+' '+x.t.slice(0,40).replace(/\n/g,' ')).join(' || '))};
// ---- быстрый проход: второй столбец шифр, третий то, что должно стоять первым ----
{
const R=(id,t,p)=>X.run(id,t,p,'enc');const enc=(t,...s)=>s.reduce((a,[id,p])=>R(id,a,p||{}),t);
const E='the primes are sacred the totient function is sacred',Q='ищи ответ там где заканчивается дорога и начинается лес';
const cs=[['морзе en',enc('meet me at midnight',['morse',{lang:'en'}]),/meet me at midnight/i],['морзе ru',enc('встретимся в полночь у моста',['morse',{lang:'ru'}]),/полночь/i],
['b64',enc(E,['b64']),/primes/i],['b64 ru',enc(Q,['b64']),/дорога/],['b64>hex',enc(E,['b64'],['hex']),/primes/i],['hex>b64>b64',enc(E,['hex'],['b64'],['b64']),/primes/i],
['цезарь>морзе>hex>b64',enc(E,['caesar',{n:7}],['morse',{lang:'en'}],['hex'],['b64']),/primes/i],['bin',enc('Hello friend',['bin']),/Hello friend/],['bin inv',enc('Hello friend',['bin',{inv:true}]),/Hello friend/],
['цезарь',enc(E,['caesar',{n:3}]),/primes/i],['цезарь ru',enc(Q,['caesar',{n:5,abc:'ru'}]),/дорога/i],['атбаш ru',enc(Q,['atbash',{abc:'ru'}]),/дорога/i],['rot13 короткий',enc('secret garden',['rot',{v:'13'}]),/secret garden/i],
['a1z26',enc('follow the white rabbit',['a1z26']),/rabbit/i],['a1z26 ru',enc('ключ лежит под камнем',['a1z26',{abc:'ru'}]),/камнем/i],['b32',enc(E,['b32']),/primes/i],['b58',enc(E,['b58']),/primes/i],['b85',enc(E,['b85']),/primes/i],
['rot13 of b64',enc(E,['b64'],['rot',{v:'13'}]),/primes/i],['b64 rev',X.rev(enc(E,['b64'])),/primes/i],['бэкон',enc('knowledge is power',['bacon',{how:'case'}]),/knowledge/i],['полибий',enc('attack at dawn tonight',['polyb']),/attack/i],
['aff',enc(E,['affine',{a:5,b:8}]),/primes/i],['rail',enc(E,['rail',{k:4}]),/primes/i],['rev+caesar',X.rev(enc(E,['caesar',{n:9}])),/primes/i],['руны',enc(E,['gem']),/primes/i],['простые',enc(E,['gem',{o:'prime'}]),/primes/i],
['url',enc(Q,['url']),/дорога/i],['mojibake','РџСЂРёРІРµС‚, РґСЂСѓРі',/Привет/],['раскладка','ghbdtn rfr ltkf',/привет как дела/i],['брайль',enc(E,['braille',{lang:'en'}]),/primes/i],['dec',enc(E,['dec']),/primes/i],['oct',enc(E,['oct']),/primes/i],
['multitap','44 33 555 555 666',/hello/i],['дерево','NATO: alpha bravo',null],['nato','sierra echo charlie romeo echo tango',/secret/i],['nato2','november india golf hotel tango',/night/i],['координаты','55.7558, 37.6173',null],['md5','5d41402abc4b2a76b9719d911017c592',null],['xor hex',X.hex(X.s2b(E).map((b,i)=>b^[0x5a,0x13,0x77][i%3])),/primes/i],['xor1 b64',X.b64e(Array.from(X.s2b(E),b=>b^0x42)),/primes/i],['AB','AABBAABBBAABBABABABAABABAABBABABBAABBABAB',null],['плоский','это обычный русский текст и его не нужно расшифровывать совсем',null],['случайные','xkqzjvwpqm',null],['gzip b64',X.b64e(require('zlib').gzipSync(E)),/primes/i],['bf','++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.',/Hello World/]];
cs.forEach(([n,c,re],i)=>{if(i%of!==part)return;let r;try{r=X.auto(c)}catch(e){r=null}if(r&&(!re||re.test(r.res[0]?.t||'')||re.test(r.res[0]?.sp||'')))ok++;else no(n,r)});
}
// ---- глубокий проход: взлом без ключа, верными должны быть 88 % букв ----
{
const e=(id,t,p)=>X.run(id,t,p,'enc');
const cs=[['виж en',e('vig',EN1,{key:'LIBER'}),EN1],['виж ru',e('vig',RU1,{key:'ЦИКАДА',abc:'ru'}),RU1],['виж короткий словарь',e('vig','MEET AT MIDNIGHT UNDER THE BRIDGE',{key:'LANTERN'}),'MEET AT MIDNIGHT UNDER THE BRIDGE'],
['замена en',X.relay?e('keysub',EN1,{key:'WISDOM'}):'',EN1],['замена ru',e('keysub',RU1,{key:'МУДРОСТЬ'}),RU1],['виж>b64',X.run('b64',e('vig',EN1,{key:'PRIMES'}),{},'enc'),EN1],['столбцы',e('column',enL,{key:'INSTAR',kp:'let'}),enL],
['замена>hex',X.run('hex',e('keysub',EN1,{key:'CICADA'}),{},'enc'),EN1],['автоключ',e('autokey',EN1,{key:'WINTER',m:'p'}),EN1],['столбцы ru 9',e('column',ruL,{key:'ПОЛНОЛУНИ',kp:'let'}),ruL],['хилл',e('hill',EN1,{key:'HILL'}),enL],
['руны vig',e('gemv',EN1,{m:'vig',key:'DIVINITY'}),X.gout(X.g2i(EN1),'lat')],['плейфер',e('playfair',EN1,{key:'CICADA'}),X.run('playfair',e('playfair',EN1,{key:'CICADA'}),{key:'CICADA'})],['xor b64',X.b64e(X.s2b(EN1).map((b,i)=>b^X.s2b('3301')[i%4])),EN1],
['энигма',e('enigma',enL.slice(0,160),{r:'II IV I',ring:'AAA',pos:'QKD'}),enL.slice(0,160)],['белиберда',[...'qzkxjwvbpmfgyhdlcurtsnioeaqzkxjwvbpmfgyhdlcurtsnioeapoiuytrewqlkjhgfdsamnbvcxz'].sort((a,b)=>((a.charCodeAt()*7919)%31)-((b.charCodeAt()*104729)%31)).join(''),null]];
cs.forEach(([n,c,w],i)=>{if(i%of!==part)return;X.seed(9);let r;try{r=X.auto(c,{deep:true})}catch(e){return no(n)}if(!w)return void ok++;
  const nz=s=>only(s,/[а-я]/i.test(w)?X.RU:X.EN).replace(/Ё/g,'Е'),g=nz(r.res[0]?.t||''),q=nz(w);let z=0;for(let i=0;i<q.length;i++)if(g[i]===q[i])z++;z>q.length*.88?ok++:no(n,r)});
}
console.log(`авторазбор ${part+1}/${of}: верно ${ok}, ошибок ${bad}`);process.exitCode=bad?1:0;
