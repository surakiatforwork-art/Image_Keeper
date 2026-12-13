const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const path = require('node:path');
const c = vm.createContext({});
vm.runInContext(fs.readFileSync(path.join(__dirname,'Code.gs'),'utf8'),c);
const plain = x=>JSON.parse(JSON.stringify(x));
const key=(a,b)=>plain(c.canonicalIdentity_(a,b));
for(const [old,expected] of [['56','00056'],['497','00497'],['6549','06549'],['05335','05335'],['15899','15899'],['0','0'],['00000','00000'],['123456','123456'],['P056','P056']]) {
  assert.deepEqual(key('7-ELEVEN',old),{account:'7-ELEVEN',branchCode:expected});
}
assert.deepEqual(key(' cj ','730'),{account:'CJ MORE',branchCode:'730'});
assert.deepEqual(key('CJ','0730'),{account:'CJ MORE',branchCode:'0730'});
assert.deepEqual(key('TOPS','56'),{account:'TOPS',branchCode:'56'});
assert.deepEqual(key('LAWSON','P0439'),{account:'LAWSON',branchCode:'P0439'});
assert.deepEqual(key('LOTUS GO FRESH','228'),{account:"LOTUS'S GO FRESH",branchCode:'228'});
assert.deepEqual(key('BIGCMINI','21226'),{account:'MINI BIG C',branchCode:'21226'});
assert.notDeepEqual(key('TOPS','56'),key('TOPS DAILY','56'));
console.log('PASS: Kotlin identity parity, sentinel and other-account preservation');

function fixture(headers) {
  const cells=(account,branchCode,shopName,route='')=>headers.map(h=>({account,branchCode,shopName,route})[h]??'');
  const rows=[headers,cells('7-ELEVEN',56,'นนทบุรี 3',7),cells('CJ',730,'CJ ท่าอิฐ',2),
    cells('CJ MORE','730','ท่าอิฐ',3),cells('TOPS',56,'Other'),cells('7-ELEVEN','0','test')];
  const formats=new Map();
  let locked=false,maxRows=rows.length;
  const sheet={
    getLastRow:()=>rows.length,getLastColumn:()=>headers.length,getMaxRows:()=>maxRows,
    insertRowsAfter:(r,n)=>{assert.equal(locked,true);assert.equal(r,maxRows);maxRows+=n;},
    getRange:(r,col,n=1,w=1)=>({
      getValues:()=>rows.slice(r-1,r-1+n).map(x=>x.slice(col-1,col-1+w)),
      setNumberFormat:f=>{assert.equal(locked,true);formats.set(r+':'+col,f);},
      setValues:v=>{assert.equal(locked,true);assert.equal(formats.get(r+':'+(headers.indexOf('branchCode')+1)),'@');
        assert.equal(typeof v[0][headers.indexOf('branchCode')],'string');rows[r-1]=v[0].slice();},
      setValue:v=>{assert.equal(locked,true);rows[r-1][col-1]=v;}
    }),
    getParent:()=>({getName:()=> 'Mock',getId:()=> 'mock',getSheetByName:()=>null}),getName:()=> 'GBKK4_List'
  };
  c.getSheet_=()=>sheet;
  c.formatDateTime_=()=> '2026-12-10T00:00:00Z';
  c.LockService={getScriptLock:()=>({waitLock:()=>{assert.equal(locked,false);locked=true;},releaseLock:()=>{locked=false;}})};
  c.SpreadsheetApp={flush:()=>assert.equal(locked,true)};
  c.jsonOutput_=p=>p;
  const get=(v)=>plain(c.doGet({parameter:{action:'branches',identityVersion:v}}));
  const post=(action,account,branchCode,shopName,v)=>{const res=plain(c.doPost({parameter:{action,account,branchCode,shopName,identityVersion:v}}));assert.equal(locked,false);return res;};
  return {rows,cells,formats,get,post};
}
for(const headers of [['account','branchCode','shopName'],['shopName','route','branchCode','account']]) {
  const {rows,cells,formats,get,post}=fixture(headers);
  const before=JSON.stringify(rows);
  const health=plain(c.doGet({parameter:{action:'health'}}));
  assert.equal(health.identityVersion,2);assert.equal(health.accountPolicyVersion,2);
  const old=get(undefined), modern=get(2);
  assert.equal(old.count,5);assert.equal(old.identityVersion,1);
  assert.equal(old.items[0].branchCode,'56');
  assert.equal(old.items[1].account,'CJ');
  assert.equal(modern.count,4);assert.equal(modern.rawCount,5);assert.equal(modern.identityVersion,2);
  assert.equal(modern.items[0].branchCode,'00056');
  assert.deepEqual(modern.items[1],{account:'CJ MORE',branchCode:'730',shopName:'ท่าอิฐ',rowNumber:4});
  assert.equal(modern.items[2].branchCode,'56');
  assert.equal(modern.items[3].branchCode,'0');
  assert.equal(JSON.stringify(rows),before);
  for(const [a,b] of [['7-ELEVEN','00056'],['7-ELEVEN','56'],['CJ','730'],['CJ MORE','730']]) {
    const r=post('addBranch',a,b,'Duplicate',2);
    assert.equal(r.error,'DUPLICATE_BRANCH');
    assert.equal(r.item.account,a==='7-ELEVEN'?'7-ELEVEN':'CJ MORE');
    assert.equal(r.item.branchCode,a==='7-ELEVEN'?'00056':'730');
  }
  assert.equal(post('addBranch','7-ELEVEN','56','Duplicate').item.branchCode,'56');
  assert.equal(post('addBranch','CJ','730','Duplicate').item.account,'CJ');
  assert.equal(post('renameBranch','CJ MORE','730','Blocked',2).error,'BRANCH_IDENTITY_CONFLICT');
  assert.equal(JSON.stringify(rows),before);
  const renamed=post('renameBranch','7-ELEVEN','00056','New name',2);
  assert.equal(renamed.ok,true);assert.equal(renamed.item.branchCode,'00056');
  assert.equal(rows[1][headers.indexOf('branchCode')],56);
  assert.equal(post('renameBranch','7-ELEVEN','56','Old client name').item.branchCode,'56');
  assert.equal(rows[1][headers.indexOf('shopName')],'Old client name');
  if(headers.includes('route')) assert.equal(rows[1][headers.indexOf('route')],7);
  const added=post('addBranch','7-ELEVEN','497','New 7',2);
  assert.equal(added.ok,true);assert.equal(added.item.branchCode,'00497');
  assert.equal(rows.at(-1)[headers.indexOf('branchCode')],'00497');
  assert.equal(formats.get(rows.length+':'+(headers.indexOf('branchCode')+1)),'@');
  assert.equal(post('addBranch','CJ','731','New CJ').item.account,'CJ MORE');
  assert.equal(post('addBranch','TOPS','497','Different account',2).item.branchCode,'497');
  assert.equal(post('renameBranch','OTHER','56','Missing',2).error,'BRANCH_NOT_FOUND');
  assert.equal(post('addBranch','LOTUS GO FRESH','228','Lotus',2).item.account,"LOTUS'S GO FRESH");
  assert.equal(post('addBranch',"LOTUS'S GO FRESH",'228','Duplicate',2).error,'DUPLICATE_BRANCH');
  assert.equal(post('renameBranch','LOTUS GO FRESH','228','Renamed Lotus',2).ok,true);
  assert.equal(post('addBranch','BIGCMINI','21226','Mini',2).item.account,'MINI BIG C');
  assert.equal(post('addBranch','MINI BIG C','21226','Duplicate',2).error,'DUPLICATE_BRANCH');
  assert.equal(post('addBranch','TOPS DAILY','497','Distinct TOPS',2).ok,true);
  const snapshot=JSON.stringify(rows);
  assert.equal(post('addBranch','7-ELEVEN','100','=1+1',2).ok,false);
  assert.equal(post('addBranch','7-ELEVEN','=1+1','Name',2).ok,false);
  assert.equal(post('renameBranch','7-ELEVEN','56','=1+1',2).ok,false);
  assert.equal(JSON.stringify(rows),snapshot);
  rows.push(cells('7-ELEVEN','00056','Unexpected different shop'));
  const conflictBefore=JSON.stringify(rows);
  assert.equal(get(2).error,'BRANCH_IDENTITY_CONFLICT');
  assert.equal(get(undefined).ok,true);
  assert.equal(post('addBranch','7-ELEVEN','56','Duplicate',2).error,'BRANCH_IDENTITY_CONFLICT');
  assert.equal(post('renameBranch','7-ELEVEN','56','Blocked',2).error,'BRANCH_IDENTITY_CONFLICT');
  assert.equal(JSON.stringify(rows),conflictBefore);
}
console.log('PASS: legacy/canonical reads, alias duplicates, rename guards, text writes, row expansion, no sheet mutation on GET/conflict');
