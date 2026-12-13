const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict'),path=require('node:path');
const c=vm.createContext({});
vm.runInContext(fs.readFileSync(path.join(__dirname,'Code.gs'),'utf8'),c);
const plain=x=>JSON.parse(JSON.stringify(x));
let data={7:{title:'GBKK4_List',rows:[['shopName','route','branchCode','account'],['Name A',3,'00497','7-ELEVEN'],['Name B',8,'497','CJ MORE'],['Unrelated',1,'888','TOPS']]}};
const secret='012345';
const props=new Map([['KEEPER_MERGE_TOKEN',secret]]);
const limitKey='KEEPER_MERGE_PIN_LIMIT_V1';
let clock=Date.now();c.Date=class extends Date{static now(){return clock;}};
let locked=false,batches=0,fail=false;
function wrapper(id){const obj=data[id];return {getSheetId:()=>Number(id),getName:()=>obj.title,getLastRow:()=>obj.rows.length,
getLastColumn:()=>obj.rows[0].length,getParent:()=>ss,getRange:(r,col,n=1,w=1)=>({getValues:()=>obj.rows.slice(r-1,r-1+n).map(x=>x.slice(col-1,col-1+w))})};}
const ss={getId:()=>'mock',getName:()=>'Mock',getSheets:()=>Object.keys(data).map(wrapper),getSheetByName:name=>{const id=Object.keys(data).find(i=>data[i].title===name);return id?wrapper(id):null}};
c.getSheet_=()=>wrapper(7);c.getSpreadsheetLastUpdated_=()=>new Date(0);c.formatDateTime_=()=> '2026-12-13';
c.jsonOutput_=x=>x;c.PropertiesService={getScriptProperties:()=>({getProperty:k=>props.get(k)||null,setProperty:(k,v)=>props.set(k,v)})};
c.LockService={getScriptLock:()=>({waitLock:()=>{assert.equal(locked,false);locked=true;},releaseLock:()=>{locked=false}})};
c.Sheets={Spreadsheets:{batchUpdate:(body,id)=>{
  assert.equal(locked,true);assert.equal(id,'mock');
  let copy=plain(data);batches++;
  for(const q of plain(body.requests)){
    if(q.addSheet){const p=q.addSheet.properties;assert.equal(p.hidden,true);copy[p.sheetId]={title:p.title,rows:[]};}
    else if(q.updateCells){const u=q.updateCells,s=copy[u.start.sheetId];assert.equal(u.fields,'userEnteredValue');while(s.rows.length<=u.start.rowIndex)s.rows.push([]);s.rows[u.start.rowIndex][u.start.columnIndex]=u.rows[0].values[0].userEnteredValue.stringValue;}
    else if(q.deleteDimension){const z=q.deleteDimension.range;copy[z.sheetId].rows.splice(z.startIndex,z.endIndex-z.startIndex);}
    else if(q.appendCells){copy[q.appendCells.sheetId].rows.push(q.appendCells.rows[0].values.map(v=>v.userEnteredValue.stringValue));}
    else throw Error('Unexpected request');
  }
  if(fail)throw Error('Simulated atomic failure');
  data=copy;
}}};
const plan={action:'mergeBranch',operationId:'a'.repeat(64),mergeToken:secret,aAccount:'7-ELEVEN',aCode:'497',aName:'Name A',bAccount:'CJ MORE',bCode:'497',bName:'Name B',account:'7-ELEVEN',branchCode:'00497',shopName:'Name B',profileSource:'1'};
const post=p=>plain(c.doPost({parameter:p}));
const before=JSON.stringify(data);
props.set('KEEPER_MERGE_TOKEN','x'.repeat(32));
assert.equal(post(plan).error,'MERGE_PIN_NOT_CONFIGURED');
props.set('KEEPER_MERGE_TOKEN',secret);
for(let i=0;i<4;i++)assert.equal(post({...plan,mergeToken:'999999'}).error,'MERGE_AUTH_REQUIRED');
assert.equal(post({...plan,mergeToken:'wrong'}).error,'MERGE_PIN_LOCKED');
assert.equal(post(plan).error,'MERGE_PIN_LOCKED');
assert.equal(batches,0);assert.equal(JSON.stringify(data),before);
clock+=300001;
assert.equal(post({...plan,mergeToken:'12345'}).error,'MERGE_AUTH_REQUIRED');
assert.equal(JSON.parse(props.get(limitKey)).failures,1);
props.set('KEEPER_MERGE_TOKEN','654321');
assert.equal(post(plan).error,'MERGE_AUTH_REQUIRED');
props.set('KEEPER_MERGE_TOKEN',secret);
console.log('PASS: six digits, leading zero, shared lockout, expiry and PIN rotation');
assert.equal(post({...plan,aName:'Changed'}).ok,false);assert.equal(batches,0);
fail=true;assert.equal(post(plan).ok,false);assert.equal(JSON.stringify(data),before);fail=false;
const done=post(plan);assert.equal(done.ok,true);assert.equal(done.receipt.target.branchCode,'00497');
assert.deepEqual(data[7].rows,[['shopName','route','branchCode','account'],['Name B',3,'00497','7-ELEVEN'],['Unrelated',1,'888','TOPS']]);
const after=JSON.stringify(data),count=batches;
assert.deepEqual(post(plan),done);assert.equal(batches,count);
assert.equal(post({...plan,shopName:'Name A'}).ok,false);assert.equal(JSON.stringify(data),after);
const snapshot=plain(c.doGet({parameter:{action:'branches',identityVersion:2}}));
assert.equal(snapshot.ok,true);assert.deepEqual(snapshot.merges,[done.receipt]);assert.equal(snapshot.count,2);
assert.equal(post({action:'addBranch',account:'CJ MORE',branchCode:'497',shopName:'Old'}).error,'RETIRED_BRANCH');
assert.equal(JSON.stringify(data),after);
assert.equal(locked,false);
console.log('PASS: authorization, stale source, atomic failure, merge receipt, leading zero, unrelated rows, idempotency, replay and retired identity guard');

// A mixed identity must never overwrite a third branch; retry after the conflict is resolved.
data[7].rows.push(['A',2,'100','TOPS'],['B',3,'200','TOPS DAILY'],['Third',4,'200','TOPS']);
const mixed={...plan,operationId:'b'.repeat(64),aAccount:'TOPS',aCode:'100',aName:'A',bAccount:'TOPS DAILY',bCode:'200',bName:'B',account:'TOPS',branchCode:'200',shopName:'B'};
const conflictBefore=JSON.stringify(data);
assert.equal(post(mixed).ok,false);
assert.equal(JSON.stringify(data),conflictBefore);
data[7].rows.pop();
assert.equal(post(mixed).ok,true);
assert.equal(data[7].rows.filter(r=>r[3]==='TOPS'&&r[2]==='200').length,1);
assert.equal(plain(c.doGet({parameter:{action:'branches',identityVersion:2}})).merges.length,2);
console.log('PASS: third-branch conflict, mixed identity and ordered ledger append');

const retired=post({action:'addBranch',identityVersion:3,account:'CJ MORE',branchCode:'497',shopName:'New branch'});
assert.equal(retired.error,'RETIRED_BRANCH');assert.equal(retired.retiredOperationId,done.receipt.operationId);
assert.equal(retired.mergedInto.branchCode,'00497');
const restore={action:'restoreBranch',identityVersion:3,operationId:'c'.repeat(64),retiredOperationId:retired.retiredOperationId,account:'CJ MORE',branchCode:'497',shopName:'New branch',mergeToken:secret};
const restoreBefore=JSON.stringify(data);
assert.equal(post({...restore,mergeToken:'999999'}).error,'MERGE_AUTH_REQUIRED');
assert.equal(post({...restore,retiredOperationId:'d'.repeat(64)}).error,'RESTORE_SYNC_REQUIRED');
assert.equal(JSON.stringify(data),restoreBefore);
fail=true;assert.equal(post(restore).ok,false);assert.equal(JSON.stringify(data),restoreBefore);fail=false;
assert.equal(post(restore).ok,true);
assert.deepEqual(data[7].rows.find(r=>r[3]==='CJ MORE'&&r[2]==='497'),['New branch','','497','CJ MORE']);
assert.equal(post(restore).error,'DUPLICATE_BRANCH');
assert.equal(post({...plan,mergeToken:secret}).error,'RESTORE_CLIENT_UPGRADE_REQUIRED');
assert.equal(plain(c.doGet({parameter:{action:'branches',identityVersion:2}})).error,'RESTORE_CLIENT_UPGRADE_REQUIRED');
const restoredSnapshot=plain(c.doGet({parameter:{action:'branches',identityVersion:3}}));
assert.equal(restoredSnapshot.merges.length,2);assert.equal(restoredSnapshot.restores.length,1);
assert.equal(restoredSnapshot.restores[0].afterMergeCount,2);
assert.equal(post({action:'addBranch',identityVersion:3,account:'CJ MORE',branchCode:'497',shopName:'New branch'}).error,'DUPLICATE_BRANCH');
const again={...plan,identityVersion:3,restoreRevision:1,operationId:'e'.repeat(64),aName:'Name B',bName:'New branch',shopName:'Name B'};
assert.equal(post({...again,restoreRevision:0}).error,'RESTORE_SYNC_REQUIRED');
assert.equal(post(again).ok,true);
const retiredAgain=post({action:'addBranch',identityVersion:3,account:'CJ MORE',branchCode:'497',shopName:'Third generation'});
assert.equal(retiredAgain.retiredOperationId,again.operationId);
assert.equal(post({...restore,operationId:'f'.repeat(64)}).error,'RESTORE_SYNC_REQUIRED');
assert.equal(post({...restore,operationId:'f'.repeat(64),retiredOperationId:again.operationId,shopName:'Third generation'}).ok,true);
const snap2=plain(c.doGet({parameter:{action:'branches',identityVersion:3}}));
assert.deepEqual(snap2.restores.map(r=>r.afterMergeCount),[2,3]);
assert.equal(snap2.merges.length,3);
console.log('PASS: retired target lookup, PIN, stale proof, atomic restore, old-client gate, repeated restore/merge generations');
