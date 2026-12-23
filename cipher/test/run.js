// Все проверки сразу: node test/run.js. Идут рядом, по числу ядер; занимают около минуты
'use strict';
const {spawn}=require('child_process'),path=require('path'),os=require('os');
const jobs=[['crack','s'],['solve',2,4],['solve',1,4],['solve',3,4],['solve',0,4],['ciphers'],['crack','p'],['crack','d'],['crack','x'],['crack','g'],['crack','h'],['files'],['modern']];
const t0=Date.now(),n=jobs.length;let bad=0,done=0;
const next=()=>{const j=jobs.shift();if(!j)return;const p=spawn(process.execPath,[path.join(__dirname,j[0]+'.test.js'),...j.slice(1).map(String)]);let o='';p.stdout.on('data',d=>o+=d);p.stderr.on('data',d=>o+=d);
  p.on('close',c=>{done++;if(c)bad++;console.log((c?'НЕТ ':'ok  ')+j.join(' ')+': '+o.trim().slice(0,1500));if(done===n){console.log(`\n${bad?'Не прошло частей: '+bad:'Всё прошло'}, ${Math.round((Date.now()-t0)/1e3)} с`);process.exitCode=bad?1:0}else next()})};
for(let i=0;i<Math.min(4,Math.max(1,os.cpus().length));i++)next();
