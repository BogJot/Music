// Запуск: события ввода, примеры, файлы, адрес вкладки
{
const EX=[['Морзе','... . -.-. .-. . -   -.- . -.--'],['Два слоя Base64','VEc5dmF5QmlaV2hwYm1RZ2RHaGxJRzFwY25KdmNnPT0='],['Цезарь по-русски','Фугкц тсжкзпрсёс шсжг рзх, льл жгояыз: нобъ озйлх тсж фхгуюп жцдсп'],
['Виженер','Vpg shctmv lleu qp tke iitdhn wvfeu tjm qlgeub eysrgau, wdiv bjeue wvvio mklpijhv ipd iontqw whg tkgkt'],['Руны','ᚪ-ᚹᚪᚱᚾᛝ-ᛒᛖᛚᛁᛖᚢᛖ-ᚾᚩᚦᛝ-ᚠᚱᚩᛗ-ᚦᛁᛋ-ᛒᚩᚩᚳ'],['Числа','20 8 5 / 11 5 25 / 9 19 / 3 9 3 1 4 1']];
let exi=0;
const box=$('#in');
const typed=U.deb(()=>U.changed(),220);
box.addEventListener('input',()=>{U.steps=U.steps.slice(0,U.at+1);U.steps[U.at]={...U.steps[U.at],t:box.value};draw();typed()});
$('#bUndo').onclick=()=>U.goto(Math.max(0,U.at-1));
$('#bClear').onclick=()=>{U.steps=[{l:'Исходный текст',t:''}];U.at=0;show();box.focus()};
$('#bEx').onclick=()=>{const e=EX[exi++%EX.length];U.steps=[{l:'Пример: '+e[0],t:e[1]}];U.at=0;show();if(U.cur.id!=='auto'&&U.cur.id!=='analysis')U.show('auto')};
$('#bFile').onclick=()=>$('#file').click();
$('#file').onchange=e=>{const f=e.target.files[0];e.target.value='';if(f)U.openFile(f)};
U.openFile=async f=>{const b=new Uint8Array(await f.arrayBuffer());const s=b.length<300000&&!X.magicOf(b)?X.utf8(b):null;if(s!==null&&/\.(txt|md|csv|json|xml|html?|js|py|log|asc|b64)$/i.test(f.name)){U.set(s.replace(/\r\n/g,'\n'),f.name)}U.show('files');U.fileIn(b,f.name)};
for(const ev of['dragenter','dragover'])document.addEventListener(ev,e=>{if([...e.dataTransfer?.types||[]].includes('Files')){e.preventDefault();$('#drop').classList.add('over')}});
document.addEventListener('dragleave',e=>{if(!e.relatedTarget)$('#drop').classList.remove('over')});
document.addEventListener('drop',e=>{const f=e.dataTransfer?.files?.[0];$('#drop').classList.remove('over');if(f){e.preventDefault();U.openFile(f)}});
document.addEventListener('paste',e=>{const f=[...e.clipboardData?.files||[]][0];if(f){e.preventDefault();U.openFile(f)}});
for(const t of U.tabs)$('#tabs').append(h('a',{href:'#'+t.id,'data-v':t.id,onclick:e=>{e.preventDefault();U.show(t.id);U.jump()}},t.n));
addEventListener('hashchange',()=>{const i=location.hash.slice(1);if(U.tabs.some(t=>t.id===i)&&U.cur?.id!==i)U.show(i,true)});
const start=d=>{const s=d?.steps?d:U.store.get('state',null);if(s?.steps?.length&&s.steps.some(x=>x.t)){U.steps=s.steps;U.at=Math.min(s.at||0,s.steps.length-1)}else U.steps=[{l:'Пример: '+EX[0][0],t:EX[0][1]}],exi=1;
  box.value=U.text;draw();const i=(location.hash||'').slice(1);U.show(U.tabs.some(t=>t.id===i)?i:'auto',true);U.warm()};
const keep=()=>({steps:U.steps.slice(-12).map(x=>({l:x.l,t:x.t.slice(0,40000)})),at:Math.max(0,U.at-Math.max(0,U.steps.length-12))});
addEventListener('pagehide',()=>U.store.set('state',keep()));setInterval(()=>U.store.set('state',keep()),8000);
try{window.claude?.hot?.snapshot?.(keep)}catch{}
if(window.claude?.hot?.ready)window.claude.hot.ready(start);else start(window.claude?.hot?.data);
}
