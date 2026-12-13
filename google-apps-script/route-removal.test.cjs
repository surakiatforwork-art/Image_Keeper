const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const path = require('node:path');
const c = vm.createContext({});
vm.runInContext(fs.readFileSync(path.join(__dirname,'Code.gs'),'utf8'),c);
for (const headers of [['account','branchCode','shopName'],['account','branchCode','shopName','route'],['shopName','route','branchCode','account']]) {
  const sheet={getLastRow:()=>2,getLastColumn:()=>headers.length,getRange:()=>({getValues:()=>[headers]})};
  const m=c.getHeaderMap_(sheet);
  const row=c.createRowData_(m,{account:'LAWSON',branchCode:'P3638',shopName:'Test',route:4});
  assert.equal(row[m.account-1],'LAWSON');
  assert.equal(row[m.branchCode-1],'P3638');
  assert.equal(row[m.shopName-1],'Test');
  if(m.route) assert.equal(row[m.route-1],'');
  const item=c.mapRowToBranchItem_(row,2,m);
  assert.deepEqual(JSON.parse(JSON.stringify(item)),{account:'LAWSON',branchCode:'P3638',shopName:'Test',rowNumber:2});
}
assert.throws(()=>c.getHeaderMap_({getLastRow:()=>2,getLastColumn:()=>2,getRange:()=>({getValues:()=>[['account','branchCode']]})}),/shopName/);
console.log('PASS: 3-column, legacy 4-column, reordered headers, required header validation');

for (const headers of [['account','branchCode','shopName'],['account','branchCode','shopName','route'],['shopName','route','branchCode','account']]) {
  const rows=[headers,headers.map(h=>({account:'LAWSON',branchCode:'P3638',shopName:'Existing',route:7})[h])];
  let locked=false;
  const formatted=new Set();
  const sheet={getLastRow:()=>rows.length,getLastColumn:()=>headers.length,
    getRange:(r,col,n,w)=>({getValues:()=>rows.slice(r-1,r-1+n).map(x=>x.slice(col-1,col-1+w)),
      setValue:v=>{assert.equal(locked,true);rows[r-1][col-1]=v;},
      setNumberFormat:f=>{assert.equal(locked,true);assert.equal(f,'@');formatted.add(r+':'+col);},
      setValues:v=>{assert.equal(locked,true);assert.ok(formatted.has(r+':'+(headers.indexOf('branchCode')+1)));rows[r-1]=v[0];}}),
    getMaxRows:()=>100, insertRowsAfter:()=>{throw Error('unexpected expansion');},
    getParent:()=>({getName:()=> 'Mock',getId:()=> 'mock',getSheetByName:()=>null}),getName:()=> 'GBKK4_List'};
  c.getSheet_=()=>sheet;
  c.SpreadsheetApp={flush:()=>assert.equal(locked,true)};
  c.formatDateTime_=()=> '2026-12-10T00:00:00Z';
  c.LockService={getScriptLock:()=>({waitLock:()=>{assert.equal(locked,false);locked=true;},releaseLock:()=>{locked=false;}})};
  c.jsonOutput_=p=>p;
  let response=c.doGet({parameter:{action:'branches'}});
  assert.equal(response.ok,true);assert.equal(response.count,1);
  assert.equal(response.items[0].branchCode,'P3638');assert.equal('route' in response.items[0],false);
  response=c.doPost({parameter:{action:'addBranch',account:' lawson ',branchCode:' p9999 ',shopName:'New',route:'99'}});
  assert.equal(response.ok,true);assert.equal(response.item.branchCode,'P9999');assert.equal('route' in response.item,false);
  assert.equal(locked,false);
  if(headers.includes('route')) {assert.equal(rows[1][headers.indexOf('route')],7);assert.equal(rows[2][headers.indexOf('route')],'');}
  response=c.doPost({parameter:{action:'addBranch',account:'LAWSON',branchCode:'P9999',shopName:'Duplicate'}});
  assert.equal(response.error,'DUPLICATE_BRANCH');assert.equal(rows.length,3);assert.equal(locked,false);
  response=c.doPost({parameter:{action:'updateRoute',account:'LAWSON',branchCode:'P3638',route:'3'}});
  assert.equal(response.ok,false);assert.equal(rows.length,3);
  if(headers.includes('route')) assert.equal(rows[1][headers.indexOf('route')],7);
  response=c.doGet({parameter:{action:'branches'}});assert.equal(response.count,2);
  const identityBefore=rows.map(r=>[r[headers.indexOf('account')],r[headers.indexOf('branchCode')]]);
  response=c.doPost({parameter:{action:'renameBranch',account:' lawson ',branchCode:' p3638 ',shopName:'Renamed'}});
  assert.equal(response.ok,true);assert.equal(response.item.shopName,'Renamed');
  assert.equal(rows[1][headers.indexOf('shopName')],'Renamed');
  assert.deepEqual(rows.map(r=>[r[headers.indexOf('account')],r[headers.indexOf('branchCode')]]),identityBefore);
  assert.equal(rows[2][headers.indexOf('shopName')],'New');
  response=c.doPost({parameter:{action:'renameBranch',account:'OTHER',branchCode:'P3638',shopName:'No'}});
  assert.equal(response.error,'BRANCH_NOT_FOUND');assert.equal(locked,false);
  response=c.doPost({parameter:{action:'renameBranch',account:'LAWSON',branchCode:'P3638',shopName:'=1+1'}});
  assert.equal(response.ok,false);assert.equal(rows[1][headers.indexOf('shopName')],'Renamed');
  if(headers.includes('route')) assert.equal(rows[1][headers.indexOf('route')],7);
}
console.log('PASS: GET branches, POST addBranch, duplicate rejection, legacy mutation rejection and legacy value preservation');

console.log('PASS: rename only shopName, preserve identities, reject missing branch and invalid name');
