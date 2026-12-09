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
