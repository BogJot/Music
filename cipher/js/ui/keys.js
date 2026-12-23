// Вкладка «Ключи»: шифрование с ключом, хеши, RSA и Диффи — Хеллман, PGP
{
const CJS='vendor/crypto-js.js',PGP='vendor/openpgp.min.js';
const split=s=>String(s).split(/[,;\n]+/).map(x=>x.trim()).filter(Boolean);
// Перебор порциями, чтобы страница не замирала. on(значение) возвращает не undefined, когда пора закончить
const slice=(gen,on,need)=>{let dead=false,rej;const p=new Promise((ok,no)=>{rej=no;const go=()=>{if(dead)return;try{const t=performance.now();while(performance.now()-t<30){const r=gen.next();if(r.done)return ok(null);const v=on(r.value);if(v!==undefined)return ok(v)}}catch(e){return no(e)}setTimeout(go)};
  (need?U.need(need):Promise.resolve()).then(go,no)});p.stop=()=>{dead=true;rej(Object.assign(Error('Остановлено'),{stop:true}))};return p};
const wait=(src,f)=>{const p=U.need(src).then(f);p.stop=null;return p};
// Байты: читаемый текст показываем текстом, остальное дампом и с кнопкой «Открыть как файл»
U.bytes=(b,o={})=>{const t=X.utf8(b),clean=t!==null&&!/[\0-\x08\x0e-\x1f\x7f]/.test(t);if(clean&&b.length)return U.out(t,o);
  const m=X.magicOf(b),e=m?m.e:'bin';return U.out(X.hex(b),{...o,sp:X.hexdump(b.subarray(0,512),0,512),notes:[...(o.notes||[]),`Получилось ${U.plural(b.length,'байт','байта','байт')}, это не текст${m?`, а файл: ${m.n}`:''}.`],more:[h('button.lnk',{onclick:()=>{U.show('files');U.fileIn(b,'расшифровка.'+e)}},'Открыть как файл'),h('button.lnk',{onclick:()=>U.save('decrypted.'+e,b)},'Скачать')]})};

U.tab('keys','Ключи',root=>{
const box=h('div');let part,api={};

// ---- AES и другие
const aes=()=>{
  const st={alg:'AES',mode:'CBC',kf:'pass',kdf:'md5',ks:'32',ivf:'hex',it:'10000',inf:'auto',...U.store.get('sym',{})},out=h('div',{'aria-live':'polite'});
  const save=()=>U.store.set('sym',{...st,key:undefined,iv:undefined});
  const key=h('input',{type:'text',id:'symKey',autocapitalize:'off',spellcheck:'false',placeholder:'пароль или ключ'}),iv=h('input.mono',{type:'text',id:'symIv',autocapitalize:'off',spellcheck:'false',placeholder:'пусто: одни нули'}),it=h('input',{type:'number',id:'symIt',min:1,max:2000000,value:st.it});
  const f={};const S=(k,o,n,cl)=>f[k]=U.f(n,U.sel(o,st[k],v=>{st[k]=v;save();vis()},'sym-'+k),cl);
  const top=h('.row',null,S('inf',[['auto','Определить самой программе'],['b64','Base64'],['hex','Шестнадцатеричный'],['txt','Обычный текст']],'Запись шифра'),S('alg',Object.entries(X.SYM).map(([k,v])=>[k,v.n]),'Алгоритм'),S('mode',X.SMODE.map(x=>[x,x]),'Режим'));
  const kr=h('.row',null,U.f('Ключ',key,'.grow'),S('kf',[['pass','Пароль (OpenSSL, CryptoJS)'],['text','Сам ключ, текстом'],['hex','Сам ключ, hex'],['b64','Сам ключ, Base64'],['md5','MD5 от текста'],['sha256','SHA-256 от текста']],'Что введено'),S('kdf',[['md5','MD5 (CryptoJS, старый OpenSSL)'],['sha256','SHA-256 (OpenSSL 1.1 и новее)'],['pbkdf2','PBKDF2 (openssl -pbkdf2)']],'Ключ из пароля'),S('ks',[['32','256 бит'],['24','192 бита'],['16','128 бит']],'Длина ключа'),f.it=U.f('Повторов PBKDF2',it),f.iv=U.f('Вектор IV',iv,'.grow'),S('ivf',[['hex','hex'],['text','текстом'],['first','в начале шифра']],'Где IV'));
  const vis=()=>{const s=X.SYM[st.alg],pw=st.kf==='pass';f.mode.hidden=!s.b;f.kdf.hidden=!pw;f.ks.hidden=!(pw&&st.alg==='AES');f.it.hidden=!(pw&&st.kdf==='pbkdf2');f.ivf.hidden=pw||!s.b||st.mode==='ECB';f.iv.hidden=f.ivf.hidden||st.ivf==='first'};
  const par=()=>({...st,key:key.value,iv:iv.value.trim(),it:+it.value||10000,ks:+st.ks});
  const src=()=>{if(!U.text.trim())throw Error('Вставьте шифр в поле наверху.');return X.inb(U.text,st.inf)};
  const act=f=>()=>{st.it=it.value;save();U.run(out,()=>wait(CJS,f),r=>out.replaceChildren(...[r].flat()))};
  const dec=act(()=>{if(!key.value)throw Error('Впишите ключ.');const p=par();let r;try{r=X.symDec(src(),p)}catch(e){throw Error(/[а-я]/i.test(e.message)?e.message:'Не подошло: проверьте ключ, режим и запись шифра.')}
    if(!r.length)throw Error('Ключ не подошёл: после расшифровки ничего не осталось.');const g=X.goodBytes(r);return U.bytes(r,{top:g>=6,step:X.SYM[p.alg].n,notes:g<6?['Похоже на случайные байты. Скорее всего, ключ, режим или IV другие.']:[]})});
  const enc=act(()=>{if(!key.value)throw Error('Впишите ключ.');if(!U.text)throw Error('Впишите текст в поле наверху.');const r=X.symEnc(X.s2b(U.text),par());let s='';for(const c of r)s+=String.fromCharCode(c);return U.out(btoa(s),{step:'Шифр '+X.SYM[st.alg].n,meta:['Base64'],notes:['В hex: '+X.hex(r).slice(0,400)]})});
  const list=()=>[...new Set([key.value,...split(U.store.get('keys',''))].filter(Boolean))];
  const all=act(()=>{const ks=list();if(!ks.length)throw Error('Впишите ключ: программа сама подберёт алгоритм, режим и запись.');const d=src(),r=[];for(const k of ks.slice(0,40))for(const x of X.symTry(d,k,iv.value.trim()))r.push({...x,k});r.sort((a,b)=>b.s-a.s);
    return r.length?r.slice(0,12).map((x,i)=>U.bytes(x.d,{top:i===0,step:x.l,meta:[h('b',null,x.l),h('span',null,'ключ '+x.k)]})):U.msg('Ни один вариант с этим ключом не дал осмысленного текста. Проверьте сам ключ: регистр букв, пробелы и раскладку.')});
  // пароль по словарю: годится для записи «Salted__» и для ключа, сделанного из слова
  const dict=()=>{let d;try{d=src()}catch(e){return out.replaceChildren(U.err(e.message))}const p=par(),big={num:false,keys:list()};let n=0;const gen=(function*(){for(const c of X.candidates(big))yield c})();const total=2.05e5;
    U.run(out,tick=>slice(gen,c=>{if(++n%200===0)tick(`Проверено ${n.toLocaleString('ru')}, сейчас «${c}»`,n/total);if(p.kf==='hex'||p.kf==='b64')throw Error('Для перебора слов выберите «Пароль», «Сам ключ, текстом», MD5 или SHA-256.');let r;try{r=X.symDec(d,{...p,key:c})}catch{return}if(r.length&&X.goodBytes(r)>=6)return{c,r}},CJS),
      r=>out.replaceChildren(r?U.bytes(r.r,{top:1,step:X.SYM[p.alg].n,meta:[h('b',null,'Ключ: '+r.c)]}):U.msg(`Ни одно слово словаря не подошло (проверено ${n.toLocaleString('ru')}). Перебирались только слова с выбранными настройками.`)))};
  key.onkeydown=e=>{if(e.key==='Enter')dec()};vis();
  const hint=h('div');api.input=t=>{hint.replaceChildren(...(/^\s*U2FsdGVkX1/.test(t)?[U.msg('Шифр начинается с U2FsdGVkX1: это «Salted__», так пишут OpenSSL и CryptoJS. Нужен пароль, вектор IV не нужен.')]:[]));if(/^\s*U2FsdGVkX1/.test(t)&&st.kf!=='pass'){st.kf='pass';$('#sym-kf').value='pass';vis()}};
  return[h('p',null,'Без ключа такой шифр не открыть никому, поэтому в загадке ключ обязательно где-то спрятан. Если он есть, а настройки неизвестны, нажмите «Подобрать настройки».'),hint,top,kr,h('.row',null,h('button.b.p',{onclick:dec},'Расшифровать'),h('button.b',{onclick:all},'Подобрать настройки'),h('button.b',{onclick:dict},'Подобрать пароль по словарю'),h('button.b',{onclick:enc},'Зашифровать')),out]};

// ---- хеши
const hash=()=>{
  const out=h('div'),res=h('div',{'aria-live':'polite'}),salt=h('input',{type:'text',id:'hashSalt',autocapitalize:'off',spellcheck:'false',placeholder:'если известна'}),words=h('input',{type:'text',id:'hashWords',placeholder:'через запятую',value:U.store.get('keys','')}),num=U.chk('Проверять числа до миллиона',true),deep=U.chk('Слова с цифрами на конце',false);
  const all=U.chk('Показать все алгоритмы',false,()=>api.input(U.text));let alg='';
  const mk=t=>{const L=Object.keys(X.HASH).filter(k=>all.box.checked||['MD5','SHA-1','SHA-256','SHA-512','CRC32','NTLM','RIPEMD-160','SHA3-256'].includes(k));const b=X.s2b(t);return[h('h3',null,'Хеши вашего текста'),h('.scroll',null,h('table',null,h('tbody',null,L.map(k=>{const x=X.hex(X.HASH[k](b));return h('tr',null,h('td.k',null,k),h('td.mono',null,x),h('td',null,h('button.lnk',{onclick:()=>U.copy(x)},'Копировать')))})))),all]};
  const crack=t=>U.run(res,tick=>{let id;const o={alg,salt:salt.value,keys:split(words.value),num:num.box.checked,deep:deep.box.checked};const tot=(o.num?1e6:0)+(o.deep?1.7e6:2e5);
      const g=(function*(){id=X.hashId(t);if(!id||!id.b)throw Error('Это не похоже на обычный хеш.');yield*X.hashCrack(id,o)})();
      return slice(g,v=>{if(v.found!==undefined)return v;if(v.done)return v;tick(`Проверено ${v.n.toLocaleString('ru')}, сейчас «${v.c}»`,v.n/tot)},CJS)},
    r=>res.replaceChildren(r&&r.found!==undefined?U.out(r.found,{top:1,step:'Из хеша',meta:[h('b',null,r.alg),r.n>0&&h('span',null,`проверено ${r.n.toLocaleString('ru')}`)],notes:r.salted?['С солью: '+r.salted]:[]}):U.msg(`Не нашлось: проверено ${U.plural(r?.n||0,'вариант','варианта','вариантов')}. Добавьте слова из загадки или включите «Слова с цифрами на конце».`)));
  api.input=async t=>{const s=t.trim();res.job?.stop?.();res.replaceChildren();if(!s)return out.replaceChildren(U.msg('Вставьте хеш в поле наверху, и программа поищет исходное слово. Обычный текст она превратит в хеши.'));
    try{await U.need(CJS)}catch(e){return out.replaceChildren(U.err(e.message))}if(t!==U.text)return;
    const L=s.split(/\s+/),id=L.length===1?X.hashId(s):null;alg='';
    if(id&&id.slow)return out.replaceChildren(U.msg(h('b',null,id.slow+'. '),'Этот хеш нарочно сделан медленным: словарь в браузере займёт дни. Ищите пароль в самой загадке.'),...mk(t));
    if(id&&id.algs.length)return out.replaceChildren(U.msg(h('p',null,h('b',null,'Похоже на хеш: '),id.algs.join(', ')+'.'),h('p',null,'Хеш нельзя расшифровать, можно только угадать исходное слово. Проверяются ваши слова, 68 тысяч слов английского и русского словаря и числа.')),
      h('.row',null,U.f('Алгоритм',U.sel([['','Все подходящие'],...id.algs.map(a=>[a,a])],'',v=>alg=v,'hashAlg')),U.f('Свои слова',words,'.grow'),U.f('Соль',salt)),h('.row',null,num,deep),h('.row',null,h('button.b.p',{onclick:()=>crack(s)},'Искать слово')),res);
    out.replaceChildren(...mk(t))};
  return[h('p',null,'Хеш это отпечаток текста постоянной длины: у MD5 32 знака, у SHA-1 40, у SHA-256 64, у SHA-512 128.'),out]};

// ---- RSA
const F1=[['n','n, модуль'],['e','e, открытая степень'],['c','c, шифр'],['p','p'],['q','q'],['d','d, закрытая степень'],['phi','φ(n)'],['dp','dp'],['dq','dq']],F2=[['n2','n₂'],['c2','c₂'],['e2','e₂'],['n3','n₃'],['c3','c₃']];
const rsa=()=>{const v={},out=h('div',{'aria-live':'polite'}),dh=h('div'),E={};
  const mk=([k,n])=>U.f(n,E[k]=h('input.mono',{type:'text',id:'rsa-'+k,inputmode:'text',autocapitalize:'off',spellcheck:'false'}));
  const go=()=>{for(const k in E)v[k]=E[k].value.trim();for(const k in v)if(v[k]&&X.pnum(v[k])===null)return out.replaceChildren(U.err(`В поле «${k}» не число. Пишите цифрами или как 0x1F.`));
    if(!Object.values(v).some(Boolean))return out.replaceChildren(U.err('Заполните хотя бы n, e и c.'));
    U.run(out,tick=>U.job('rsa',[{...v},{ms:20000}],tick),r=>{const a=[];for(const x of r.ans||[]){a.push(h('h3',null,'Ответ: '+x.how));const t=x.t||[];if(t.length)t.forEach(([l,s],i)=>a.push(U.out(s,{top:i===0,step:'RSA',meta:[l]})));if(x.m!==undefined)a.push(U.kv([['m, числом',String(x.m)]]))}
      if(!a.length)a.push(U.msg(r.d?'Закрытый ключ найден, но шифра c нет.':'Разложить n не получилось. Слабые ключи так открываются, настоящий ключ от 1024 бит нет.'));if(r.steps?.length)a.push(h('h3',null,'Ход решения'),h('.scroll',null,U.kv(r.steps)));out.replaceChildren(...a)})};
  const grab=t=>{let n=0;for(const m of t.matchAll(/(?:^|[^a-z0-9_])(n|e|d|p|q|c|phi|φ|dp|dq|n2|c2|e2|n3|c3|n1|c1|e1|N)\s*[=:]\s*(0x[0-9a-f]+|\d+)/gi)){let k=m[1].toLowerCase().replace('φ','phi').replace(/1$/,'');if(E[k]){E[k].value=m[2];n++}}return n};
  const ex=()=>{for(const k in E)E[k].value='';const p=1000003n,q=998244353n,m=BigInt('0x'+X.hex(X.s2b('3301')));E.n.value=String(p*q);E.e.value='65537';E.c.value=String(X.pow(m,65537n,p*q));go()};
  const G={};const dg=([k,n])=>U.f(n,G[k]=h('input.mono',{type:'text',id:'dh-'+k,spellcheck:'false'}));
  const dhGo=()=>{const[g,p,a,b]=['g','p','a','b'].map(k=>X.pnum(G[k].value.trim()||'x'));if(g===null||p===null||a===null||p<3n)return dh.replaceChildren(U.err('Нужны g, p и открытое число A.'));if(p>10n**13n)return dh.replaceChildren(U.err('p слишком велико: перебор справляется примерно до 13 цифр.'));
    U.run(dh,()=>new Promise(ok=>setTimeout(()=>ok({x:X.dlog(g%p,a%p,p)}),30)),({x})=>dh.replaceChildren(x===null?U.msg('Такой степени нет: проверьте числа.'):U.kv([['a: g в степени a даёт A',String(x)],...(b!==null?[['Общий секрет',String(X.pow(b,x,p))]]:[])])))};
  api.input=t=>{if(grab(t))out.replaceChildren(U.msg('Числа взяты из текста наверху. Нажмите «Решить».'))};
  return[h('p',null,'Впишите то, что известно. Программа пробует разложить n на множители, маленькую степень, близкие p и q, атаку Винера, общий модуль и рассылку одного сообщения.'),h('.cols',null,F1.map(mk)),h('details',null,h('summary',null,'Второй и третий ключ'),h('.cols',null,F2.map(mk))),
    h('.row',null,h('button.b.p',{onclick:go},'Решить'),h('button.b',{onclick:ex},'Пример'),h('button.b',{onclick:()=>{for(const k in E)E[k].value='';out.replaceChildren()}},'Очистить')),out,
    h('details',null,h('summary',null,'Обмен ключами Диффи — Хеллмана'),h('p',null,'Находит секретную степень по открытым числам, если модуль небольшой.'),h('.cols',null,[['g','g, основание'],['p','p, модуль'],['a','A, первое открытое число'],['b','B, второе открытое число']].map(dg)),h('.row',null,h('button.b',{onclick:dhGo},'Найти')),dh)]};

// ---- PGP
const ru=e=>{const m=String(e.message||e);if(/[а-я]/i.test(m))return m;if(/Modification detected|passphrase|decrypt|Session key/i.test(m))return'Пароль или ключ не подошёл.';if(/armor|Misformed|ascii/i.test(m))return'Блок PGP повреждён: проверьте, что скопированы все строки, включая BEGIN и END.';return'PGP: '+m};
const pgp=()=>{const ta=(id,ph,rows)=>h('textarea.a',{id,rows,placeholder:ph,spellcheck:'false',autocapitalize:'off'}),msg=ta('pgpMsg','-----BEGIN PGP SIGNED MESSAGE-----',7),key=ta('pgpKey','-----BEGIN PGP PUBLIC KEY BLOCK-----',5),pass=h('input',{type:'text',id:'pgpPass',autocapitalize:'off',spellcheck:'false'}),out=h('div',{'aria-live':'polite'});
  const go=()=>{if(!msg.value.trim())return out.replaceChildren(U.err('Вставьте сообщение PGP или ключ.'));U.run(out,()=>{const p=U.need(PGP).then(()=>X.pgp(msg.value,key.value,pass.value)).catch(e=>{throw Error(ru(e))});return p},r=>{const a=[];
    if(r.sig)a.push(r.sig==='ok'?U.msg(h('b',null,'Подпись верна. '),'Сообщение подписано владельцем этого ключа и не изменено.'):r.sig==='bad'?U.err('Подпись не сходится: текст изменён или ключ чужой.'):U.msg(h('b',null,'Подпись есть, проверить нечем. '),'Нужен открытый ключ автора.'));
    if(r.text!==undefined&&r.text!==null)a.push(U.out(r.text,{top:1,step:'PGP'}));else if(r.bytes)a.push(U.bytes(r.bytes,{top:1,step:'PGP'}));if(r.rows?.length)a.push(h('.scroll',null,U.kv(r.rows)));out.replaceChildren(...a)})};
  api.input=t=>{if(/-----BEGIN PGP/.test(t)){if(/BEGIN PGP PUBLIC KEY/.test(t)&&!/BEGIN PGP (SIGNED )?MESSAGE/.test(t)&&msg.value)key.value=t;else msg.value=t}};
  return[h('p',null,'Цикада подписывала каждое сообщение, чтобы отличать себя от подражателей. Здесь можно проверить подпись, расшифровать сообщение паролем или закрытым ключом и посмотреть, что записано в самом ключе.'),
    U.f('Сообщение или ключ',msg,'.wide'),U.f('Ключ автора или ваш закрытый ключ',key,'.wide'),h('.row',null,U.f('Пароль, если нужен',pass,'.grow')),h('.row',null,h('button.b.p',{onclick:go},'Проверить'),h('button.b',{onclick:()=>{key.value=X.CICADA_KEY.trim();U.toast('Вставлен ключ Цикады 3301')}},'Вставить ключ Цикады 3301')),out]};

const P={aes,hash,rsa,pgp};
const show=v=>{part=P[v]?v:'aes';U.store.set('key',part);seg.set(part);api={};box.replaceChildren(...P[part]());api.input?.(U.text)};
const seg=U.seg([['aes','AES и другие'],['hash','Хеши'],['rsa','RSA'],['pgp','PGP']],'aes',v=>show(v),'Раздел');
root.append(...U.head('Ключи','Современные шифры, для которых нужен ключ: пароль, число или файл.'),seg,box);show(U.store.get('key','aes'));
U.keyTab=show;
return{input:t=>api.input?.(t)}});
}
