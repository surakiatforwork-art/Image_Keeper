var CONFIG = {
  SPREADSHEET_ID: '',
  SHEET_NAME: 'GBKK4_List',
  HEADERS: {
    account: 'account',
    branchCode: 'branchCode',
    shopName: 'shopName'
  },
  ACTIONS: {
    health: 'health',
    branches: 'branches',
    addBranch: 'addBranch',
    renameBranch: 'renameBranch',
    updateRoute: 'updateRoute'
  }
};

function doGet(e) {
  var action = getAction_(e);

  try {
    switch (action) {
      case CONFIG.ACTIONS.health:
        return jsonOutput_(buildHealthResponse_());
      case CONFIG.ACTIONS.branches:
        var readLock=LockService.getScriptLock();readLock.waitLock(30000);
        try{return jsonOutput_(buildBranchesResponse_(wantsCanonical_(e && e.parameter),e && e.parameter));}
        finally{readLock.releaseLock();}
      default:
        return jsonOutput_(errorResponse_(action, 'Unsupported GET action.'));
    }
  } catch (error) {
    return jsonOutput_(errorResponse_(action, error.message));
  }
}

function doPost(e) {
  var request = getRequestData_(e);
  var action = request.action;

  try {
    switch (action) {
      case CONFIG.ACTIONS.addBranch:
        return jsonOutput_(handleAddBranch_(request));
      case CONFIG.ACTIONS.renameBranch:
        return jsonOutput_(handleRenameBranch_(request));
      case 'mergeBranch':
        return jsonOutput_(handleMergeBranch_(request));
      case 'restoreBranch':
        return jsonOutput_(handleRestoreBranch_(request));
      case CONFIG.ACTIONS.updateRoute:
        return jsonOutput_(errorResponse_(action, 'Route is no longer supported.'));
      default:
        return jsonOutput_(errorResponse_(action, 'Unsupported POST action.'));
    }
  } catch (error) {
    return jsonOutput_(errorResponse_(action, error.message));
  }
}

function buildHealthResponse_() {
  var sheet = getSheet_();
  var spreadsheet = sheet.getParent();

  return {
    ok: true,
    action: CONFIG.ACTIONS.health,
    spreadsheetName: spreadsheet.getName(),
    sheet: sheet.getName(),
    updatedAt: formatDateTime_(getSpreadsheetLastUpdated_(spreadsheet)),
    timestamp: formatDateTime_(new Date()),
    identityVersion: 2,
    accountPolicyVersion: 2,
    message: 'Branch Photo Vault Apps Script is healthy.'
  };
}

function buildBranchesResponse_(canonical,request) {
  var sheet = getSheet_();
  var spreadsheet = sheet.getParent();
  var headerMap = getHeaderMap_(sheet);
  var lastRow = sheet.getLastRow();
  var lastColumn = sheet.getLastColumn();
  var items = [];

  if (lastRow >= 2 && lastColumn > 0) {
    var values = sheet.getRange(2, 1, lastRow - 1, lastColumn).getValues();

    for (var i = 0; i < values.length; i++) {
      var row = values[i];
      var rowNumber = i + 2;
      if (isRowEmpty_(row)) {
        continue;
      }

      items.push(mapRowToBranchItem_(row, rowNumber, headerMap));
    }
  }

  var events=branchEvents_(spreadsheet),restores=restoreEvents_(events);
  if(restores.length&&!restoreAware_(request))return {ok:false,error:'RESTORE_CLIENT_UPGRADE_REQUIRED'};
  var rawCount = items.length;
  // Unversioned clients must keep their original local photo keys until upgraded.
  if (canonical) items = canonicalSnapshot_(items);
  return {
    ok: true,
    action: CONFIG.ACTIONS.branches,
    identityVersion: restoreAware_(request)?3:(canonical ? 2 : 1),
    accountPolicyVersion: 2,
    rawCount: rawCount,
    spreadsheetName: spreadsheet.getName(),
    sheet: sheet.getName(),
    updatedAt: formatDateTime_(getSpreadsheetLastUpdated_(spreadsheet)),
    count: items.length,
    items: items,
    merges: canonical ? events.filter(function(r){return !r.restored;}) : [],
    restores: restoreAware_(request)?restores:[]
  };
}

function handleAddBranch_(request) {
  var rawAccount = normalizeText_(request.account, true);
  var rawCode = normalizeText_(request.branchCode, true);
  var key = canonicalIdentity_(rawAccount, rawCode);
  var account = key.account;
  var branchCode = key.branchCode;
  var shopName = normalizeText_(request.shopName, false);
  var lock = LockService.getScriptLock();

  if (!account) {
    throw new Error('account is required.');
  }
  if (!branchCode) {
    throw new Error('branchCode is required.');
  }
  if (!shopName) {
    throw new Error('shopName is required.');
  }
  if ([account, branchCode, shopName].some(function(v) { return v.charAt(0) === '='; })) {
    throw new Error('Formula values are not allowed.');
  }

  lock.waitLock(30000);
  try {
    var sheet = getSheet_();
    var spreadsheet = sheet.getParent();
    var headerMap = getHeaderMap_(sheet);
    var events=branchEvents_(spreadsheet);
    if(restoreEvents_(events).length&&!restoreAware_(request))return {ok:false,error:'RESTORE_CLIENT_UPGRADE_REQUIRED'};
    var retired=retiredMergeKeys_(events), prior=retired[mergeKey_({account:account,branchCode:branchCode})];
    if(prior)return {ok:false,action:CONFIG.ACTIONS.addBranch,error:'RETIRED_BRANCH',retiredOperationId:prior.operationId,mergedInto:activeMergeTarget_(prior,retired)};
    var matches = findBranchRows_(sheet, headerMap, account, branchCode);
    if (matches.length) {
      var existing = resolveBranchGroup_(matches);
      var legacy = matches.find(function(item) {
        return normalizeText_(item.account,true) === rawAccount &&
          normalizeText_(item.branchCode,true) === rawCode;
      }) || existing.raw;
      return {
        ok: false,
        action: CONFIG.ACTIONS.addBranch,
        message: 'Branch already exists.',
        error: 'DUPLICATE_BRANCH',
        restoreRevision:restoreEvents_(events).length,
        item: wantsCanonical_(request) ? existing.canonical : legacy,
        updatedAt: formatDateTime_(new Date())
      };
    }

    var rowData = createRowData_(headerMap, {
      account: account,
      branchCode: branchCode,
      shopName: shopName
    });

    var rowNumber = sheet.getLastRow() + 1;
    if (rowNumber > sheet.getMaxRows()) sheet.insertRowsAfter(sheet.getMaxRows(),1);
    // Format the code before writing, so Sheets cannot discard leading zeroes.
    sheet.getRange(rowNumber, headerMap[CONFIG.HEADERS.branchCode]).setNumberFormat('@');
    sheet.getRange(rowNumber, 1, 1, rowData.length).setValues([rowData]);
    SpreadsheetApp.flush();
    var item = {
      account: account,
      branchCode: branchCode,
      shopName: shopName,
      rowNumber: rowNumber
    };

    return {
      ok: true,
      action: CONFIG.ACTIONS.addBranch,
      message: 'Branch added successfully.',
      restoreRevision:restoreEvents_(events).length,
      spreadsheetName: spreadsheet.getName(),
      sheet: sheet.getName(),
      item: item,
      updatedAt: formatDateTime_(getSpreadsheetLastUpdated_(spreadsheet))
    };
  } finally {
    lock.releaseLock();
  }
}

function handleRenameBranch_(request) {
  var account = normalizeText_(request.account, true);
  var branchCode = normalizeText_(request.branchCode, true);
  var shopName = normalizeText_(request.shopName, false);
  if (!account || !branchCode || !shopName || shopName.charAt(0) === '=') {
    throw new Error('Valid account, branchCode and shopName are required.');
  }
  var lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    var sheet = getSheet_();
    if(restoreEvents_(branchEvents_(sheet.getParent())).length&&!restoreAware_(request))return {ok:false,error:'RESTORE_CLIENT_UPGRADE_REQUIRED'};
    var headerMap = getHeaderMap_(sheet);
    var matches = findBranchRows_(sheet, headerMap, account, branchCode);
    if (!matches.length) return {ok:false, action:CONFIG.ACTIONS.renameBranch, error:'BRANCH_NOT_FOUND'};
    if (matches.length !== 1) return {ok:false, action:CONFIG.ACTIONS.renameBranch,
      error:'BRANCH_IDENTITY_CONFLICT', message:'Resolve duplicate sheet rows before renaming.'};
    var target = matches[0];
    // Only the name cell is mutable; never update account or branch code.
    sheet.getRange(target.rowNumber, headerMap[CONFIG.HEADERS.shopName]).setValue(shopName);
    SpreadsheetApp.flush();
    var item = wantsCanonical_(request) ? canonicalItem_(target) : target;
    item.shopName = shopName;
    return {ok:true, action:CONFIG.ACTIONS.renameBranch, item:item,
      updatedAt:formatDateTime_(new Date())};
  } finally {
    lock.releaseLock();
  }
}

function wantsCanonical_(request) {
  return request && ['2','3'].indexOf(String(request.identityVersion))>=0;
}

function canonicalIdentity_(account, branchCode) {
  var a = normalizeText_(account, false);
  var code = normalizeText_(branchCode, false);
  var upper = a.toUpperCase();
  if (upper === 'CJ' || upper === 'CJ MORE') a = 'CJ MORE';
  else if (upper === 'LOTUS GO FRESH' || upper === "LOTUS'S GO FRESH") a = "LOTUS'S GO FRESH";
  else if (upper === 'BIGCMINI' || upper === 'MINI BIG C') a = 'MINI BIG C';
  else if (upper === '7-ELEVEN') a = '7-ELEVEN';
  if (a === '7-ELEVEN' && /^[0-9]{1,5}$/.test(code) && /[1-9]/.test(code)) {
    code = ('00000' + code).slice(-5);
  }
  return {account:a, branchCode:code};
}

function canonicalItem_(item) {
  var key = canonicalIdentity_(item.account,item.branchCode);
  return {account:key.account,branchCode:key.branchCode,shopName:item.shopName,rowNumber:item.rowNumber};
}

function resolveBranchGroup_(items) {
  var key = canonicalIdentity_(items[0].account,items[0].branchCode);
  var names = items.map(function(item) { return item.shopName.trim(); });
  var knownCj730 = items.length > 1 && key.account === 'CJ MORE' && key.branchCode === '730' &&
    names.every(function(name) { return name === 'ท่าอิฐ' || name === 'CJ ท่าอิฐ'; });
  if (!knownCj730 && names.some(function(name) { return name !== names[0]; })) {
    throw new Error('BRANCH_IDENTITY_CONFLICT');
  }
  var preferred = items.find(function(item) {
    return item.account === key.account && item.branchCode === key.branchCode;
  }) || items[0];
  var canonical = canonicalItem_(preferred);
  if (knownCj730) canonical.shopName = 'ท่าอิฐ';
  return {raw:preferred,canonical:canonical};
}

function canonicalSnapshot_(items) {
  var groups = new Map();
  items.forEach(function(item) {
    var key = canonicalIdentity_(item.account,item.branchCode);
    if (!key.account || !key.branchCode || !item.shopName) throw new Error('INVALID_BRANCH_ROW');
    var id = JSON.stringify([key.account,key.branchCode]);
    if (!groups.has(id)) groups.set(id,[]);
    groups.get(id).push(item);
  });
  return Array.from(groups.values()).map(function(group) { return resolveBranchGroup_(group).canonical; });
}

function findBranchRows_(sheet, headerMap, account, branchCode) {
  var lastRow = sheet.getLastRow();
  var lastColumn = sheet.getLastColumn();
  if (lastRow < 2 || lastColumn === 0) return [];
  var key = canonicalIdentity_(account,branchCode);
  var values = sheet.getRange(2, 1, lastRow - 1, lastColumn).getValues();
  var matches = [];
  for (var i = 0; i < values.length; i++) {
    var row = values[i];
    if (isRowEmpty_(row)) continue;
    var item = mapRowToBranchItem_(row,i+2,headerMap);
    var candidate = canonicalIdentity_(item.account,item.branchCode);
    if (candidate.account.toUpperCase() === key.account.toUpperCase() &&
        candidate.branchCode.toUpperCase() === key.branchCode.toUpperCase()) matches.push(item);
  }
  return matches;
}

function getSheet_() {
  var spreadsheet = CONFIG.SPREADSHEET_ID
    ? SpreadsheetApp.openById(CONFIG.SPREADSHEET_ID)
    : SpreadsheetApp.getActiveSpreadsheet();

  if (!spreadsheet) {
    throw new Error('Spreadsheet not found. Set CONFIG.SPREADSHEET_ID or bind this script to a spreadsheet.');
  }

  var sheet = spreadsheet.getSheetByName(CONFIG.SHEET_NAME);
  if (!sheet) {
    throw new Error('Sheet not found: ' + CONFIG.SHEET_NAME);
  }

  return sheet;
}

function getHeaderMap_(sheet) {
  if (sheet.getLastRow() < 1 || sheet.getLastColumn() < 1) {
    throw new Error('Sheet header row is missing.');
  }

  var headers = sheet.getRange(1, 1, 1, sheet.getLastColumn()).getValues()[0];
  var headerMap = {};

  for (var i = 0; i < headers.length; i++) {
    var headerName = String(headers[i]).trim();
    if (headerName) {
      headerMap[headerName] = i + 1;
    }
  }

  assertRequiredHeader_(headerMap, CONFIG.HEADERS.account);
  assertRequiredHeader_(headerMap, CONFIG.HEADERS.branchCode);
  assertRequiredHeader_(headerMap, CONFIG.HEADERS.shopName);

  return headerMap;
}

function assertRequiredHeader_(headerMap, headerName) {
  if (!headerMap[headerName]) {
    throw new Error('Missing required header: ' + headerName);
  }
}

function mapRowToBranchItem_(row, rowNumber, headerMap) {
  return {
    account: getCellByHeader_(row, headerMap, CONFIG.HEADERS.account),
    branchCode: getCellByHeader_(row, headerMap, CONFIG.HEADERS.branchCode),
    shopName: getCellByHeader_(row, headerMap, CONFIG.HEADERS.shopName),
    rowNumber: rowNumber
  };
}

function createRowData_(headerMap, payload) {
  var rowData = [];
  var lastColumn = 0;
  for (var key in headerMap) {
    if (headerMap[key] > lastColumn) {
      lastColumn = headerMap[key];
    }
  }

  for (var i = 0; i < lastColumn; i++) {
    rowData.push('');
  }

  rowData[headerMap[CONFIG.HEADERS.account] - 1] = payload.account;
  rowData[headerMap[CONFIG.HEADERS.branchCode] - 1] = payload.branchCode;
  rowData[headerMap[CONFIG.HEADERS.shopName] - 1] = payload.shopName;

  return rowData;
}

function getCellByHeader_(row, headerMap, headerName) {
  var columnIndex = headerMap[headerName];
  if (!columnIndex) {
    return '';
  }

  var value = row[columnIndex - 1];
  return value === null || value === undefined ? '' : String(value).trim();
}

function isRowEmpty_(row) {
  for (var i = 0; i < row.length; i++) {
    if (String(row[i]).trim() !== '') {
      return false;
    }
  }
  return true;
}

function getRequestData_(e) {
  var data = {};

  if (e && e.parameter) {
    copyProperties_(e.parameter, data);
  }

  if (e && e.postData && e.postData.contents) {
    var bodyText = String(e.postData.contents).trim();
    if (bodyText && looksLikeJson_(bodyText)) {
      var jsonData = JSON.parse(bodyText);
      copyProperties_(jsonData, data);
    }
  }

  data.action = String(data.action || '').trim();
  return data;
}

function getAction_(e) {
  var action = e && e.parameter && e.parameter.action ? String(e.parameter.action).trim() : '';
  return action;
}

function copyProperties_(source, target) {
  if (!source) {
    return;
  }

  for (var key in source) {
    if (Object.prototype.hasOwnProperty.call(source, key) && source[key] !== undefined) {
      target[key] = source[key];
    }
  }
}

function looksLikeJson_(text) {
  return text.indexOf('{') === 0 && text.lastIndexOf('}') === text.length - 1;
}

function normalizeText_(value, upperCase) {
  if (value === null || value === undefined) {
    return '';
  }

  var text = String(value).trim();
  return upperCase ? text.toUpperCase() : text;
}

function getSpreadsheetLastUpdated_(spreadsheet) {
  try {
    return DriveApp.getFileById(spreadsheet.getId()).getLastUpdated();
  } catch (error) {
    return new Date();
  }
}

function formatDateTime_(date) {
  return Utilities.formatDate(date, Session.getScriptTimeZone(), "yyyy-MM-dd'T'HH:mm:ssXXX");
}

function errorResponse_(action, message) {
  return {
    ok: false,
    action: action || null,
    message: message || 'Unknown error.',
    error: message || 'Unknown error.',
    updatedAt: formatDateTime_(new Date())
  };
}

function jsonOutput_(payload) {
  return ContentService
    .createTextOutput(JSON.stringify(payload))
    .setMimeType(ContentService.MimeType.JSON);
}

// Merge is opt-in: enable the Advanced Sheets service and configure a private
// KEEPER_MERGE_TOKEN script property. No destructive action is exposed without it.
var MERGE_LEDGER_NAME = '_Keeper_Merge_Log_v1';
function mergeKey_(item) {
  var key=canonicalIdentity_(item.account,item.branchCode);
  return JSON.stringify([key.account.toUpperCase(),key.branchCode.toUpperCase()]);
}
function mergeName_(key,name) {
  var n=String(name||'').trim();
  if(key.account==='7-ELEVEN' && /^[0-9]{5}$/.test(key.branchCode) && /[1-9]/.test(key.branchCode)) {
    var bare=key.branchCode.replace(/^0+/,'');
    var m=n.match(new RegExp('^0*'+bare+'\\s+(.+)$'));
    if(m&&m[1].trim())n=m[1].trim();
  }
  return n;
}
function restoreAware_(request){return request&&String(request.identityVersion)==='3';}
function branchEvents_(spreadsheet) {
  var ledger=spreadsheet.getSheetByName(MERGE_LEDGER_NAME);
  if(!ledger)return [];
  if(ledger.getLastRow()<1||String(ledger.getRange(1,1).getValues()[0][0])!=='receipt_v1')throw new Error('MERGE_LEDGER_INVALID');
  if(ledger.getLastRow()===1)return [];
  var seen={};
  return ledger.getRange(2,1,ledger.getLastRow()-1,1).getValues().map(function(row){
    var r=JSON.parse(String(row[0]));
    if(!r||!(/^[a-f0-9]{64}$/).test(r.operationId)||seen[r.operationId]||
       (r.restored?(!r.restored.account||!r.restored.branchCode||!r.restored.shopName||!(/^[a-f0-9]{64}$/).test(r.retiredOperationId)):(!r.sourceA||!r.sourceB||!r.target)))throw new Error('MERGE_LEDGER_INVALID');
    seen[r.operationId]=true;
    return r;
  });
}
function mergeReceipts_(spreadsheet){return branchEvents_(spreadsheet).filter(function(r){return !r.restored;});}
function restoreEvents_(events){
  var count=0,out=[];
  events.forEach(function(r){if(r.restored)out.push({operationId:r.operationId,restored:r.restored,retiredOperationId:r.retiredOperationId,afterMergeCount:count});else count++;});
  return out;
}
function retiredMergeKeys_(events) {
  var keys={};
  events.forEach(function(r){
    if(r.restored){delete keys[mergeKey_(r.restored)];return;}
    [r.sourceA,r.sourceB].forEach(function(s){if(mergeKey_(s)!==mergeKey_(r.target))keys[mergeKey_(s)]=r;});
  });
  return keys;
}
function activeMergeTarget_(receipt,retired){
  var t=receipt.target,seen={};
  while(retired[mergeKey_(t)]){var k=mergeKey_(t);if(seen[k])throw new Error('MERGE_LEDGER_INVALID');seen[k]=true;t=retired[k].target;}
  return t;
}
function mergeTextCell_(sheetId,row,col,value) {
  return {updateCells:{start:{sheetId:sheetId,rowIndex:row-1,columnIndex:col-1},
    rows:[{values:[{userEnteredValue:{stringValue:String(value)}}]}],fields:'userEnteredValue'}};
}
// The failure budget is shared by all callers and survives script executions.
function authorizeMergePin_(pin) {
  var lock=LockService.getScriptLock();lock.waitLock(30000);
  try {
    var props=PropertiesService.getScriptProperties();
    var secret=props.getProperty('KEEPER_MERGE_TOKEN');
    if(!/^[0-9]{6}$/.test(secret||''))return 'MERGE_PIN_NOT_CONFIGURED';
    var now=Date.now(),windowMs=5*60*1000,key='KEEPER_MERGE_PIN_LIMIT_V1';
    var state=JSON.parse(props.getProperty(key)||'{}');
    if(Number(state.lockedUntil)>now)return 'MERGE_PIN_LOCKED';
    if(!state.started||now-state.started>=windowMs||state.lockedUntil)state={started:now,failures:0};
    if(typeof pin==='string'&&/^[0-9]{6}$/.test(pin)&&pin===secret)return null;
    state.failures=(Number(state.failures)||0)+1;
    if(state.failures>=5)state.lockedUntil=now+windowMs;
    props.setProperty(key,JSON.stringify(state));
    return state.lockedUntil?'MERGE_PIN_LOCKED':'MERGE_AUTH_REQUIRED';
  }finally{lock.releaseLock();}
}
function handleMergeBranch_(request) {
  var authError=authorizeMergePin_(request.mergeToken);
  if(authError)return {ok:false,error:authError};
  if(typeof Sheets==='undefined'||!Sheets.Spreadsheets)return {ok:false,error:'MERGE_SERVICE_NOT_ENABLED'};
  var id=String(request.operationId||'');
  if(!/^[a-f0-9]{64}$/.test(id))throw new Error('INVALID_OPERATION_ID');
  var a=canonicalIdentity_(request.aAccount,request.aCode),b=canonicalIdentity_(request.bAccount,request.bCode);
  var t=canonicalIdentity_(request.account,request.branchCode);
  var aName=String(request.aName||'').trim(),bName=String(request.bName||'').trim();
  var name=String(request.shopName||'').trim(),profile=Number(request.profileSource);
  var accounts=['7-ELEVEN','CJ MORE',"LOTUS'S GO FRESH",'MINI BIG C','TOPS','TOPS DAILY','JIFFY','LAWSON'];
  function valid(k){return accounts.indexOf(k.account)>=0&&/^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$/.test(k.branchCode)&&/[^0]/.test(k.branchCode)&&
    (k.account!=='7-ELEVEN'||/^[0-9]{5}$/.test(k.branchCode));}
  if(!valid(a)||!valid(b)||!valid(t)||mergeKey_(a)===mergeKey_(b)||
     [0,1,2].indexOf(profile)<0||!name||name.length>512||name.charAt(0)==='='||
     !aName||!bName||[a.account,b.account].indexOf(t.account)<0||
     [canonicalIdentity_(t.account,a.branchCode).branchCode,canonicalIdentity_(t.account,b.branchCode).branchCode].indexOf(t.branchCode)<0||
     [mergeName_(t,aName),mergeName_(t,bName)].indexOf(name)<0)throw new Error('INVALID_MERGE_PLAN');
  var lock=LockService.getScriptLock();lock.waitLock(30000);
  try {
    var sheet=getSheet_(),ss=sheet.getParent(),headers=getHeaderMap_(sheet);
    var receipts=branchEvents_(ss),revision=restoreEvents_(receipts).length;
    if(revision&&!restoreAware_(request))return {ok:false,error:'RESTORE_CLIENT_UPGRADE_REQUIRED'};
    if(restoreAware_(request)&&String(request.restoreRevision)!==String(revision))return {ok:false,error:'RESTORE_SYNC_REQUIRED'};
    var old=receipts.find(function(r){return r.operationId===id;});
    if(old&&old.restored)throw new Error('OPERATION_CONFLICT');
    if(old){
      if(mergeKey_(old.sourceA)!==mergeKey_(a)||mergeKey_(old.sourceB)!==mergeKey_(b)||
         mergeKey_(old.target)!==mergeKey_(t)||old.target.shopName!==name||old.profileSource!==profile||
         old.sourceA.shopName!==aName||old.sourceB.shopName!==bName)throw new Error('OPERATION_CONFLICT');
      return {ok:true,receipt:old};
    }
    var retired=retiredMergeKeys_(receipts);
    if(retired[mergeKey_(a)]||retired[mergeKey_(b)]||retired[mergeKey_(t)])throw new Error('RETIRED_BRANCH');
    var ar=findBranchRows_(sheet,headers,a.account,a.branchCode),br=findBranchRows_(sheet,headers,b.account,b.branchCode);
    if(ar.length!==1||br.length!==1)throw new Error('MERGE_SOURCE_CONFLICT');
    if(mergeName_(a,ar[0].shopName)!==aName||mergeName_(b,br[0].shopName)!==bName)throw new Error('MERGE_SOURCE_CHANGED');
    var tr=findBranchRows_(sheet,headers,t.account,t.branchCode);
    if(tr.some(function(row){return row.rowNumber!==ar[0].rowNumber&&row.rowNumber!==br[0].rowNumber;}))throw new Error('MERGE_TARGET_CONFLICT');
    var keep=mergeKey_(t)===mergeKey_(b)?br[0]:ar[0],remove=keep===ar[0]?br[0]:ar[0];
    var sid=sheet.getSheetId();
    var receipt={operationId:id,sourceA:{account:a.account,branchCode:a.branchCode,shopName:aName},
      sourceB:{account:b.account,branchCode:b.branchCode,shopName:bName},
      target:{account:t.account,branchCode:t.branchCode,shopName:name,rowNumber:keep.rowNumber-(remove.rowNumber<keep.rowNumber?1:0)},profileSource:profile};
    var ledger=ss.getSheetByName(MERGE_LEDGER_NAME),lid;
    var requests=[];
    if(!ledger){
      var ids=ss.getSheets().map(function(s){return s.getSheetId();});
      lid=1;while(ids.indexOf(lid)>=0)lid++;
      requests.push({addSheet:{properties:{sheetId:lid,title:MERGE_LEDGER_NAME,hidden:true,gridProperties:{rowCount:100,columnCount:1}}}});
      requests.push(mergeTextCell_(lid,1,1,'receipt_v1'));
    }else lid=ledger.getSheetId();
    requests.push(mergeTextCell_(sid,keep.rowNumber,headers.account,t.account));
    requests.push(mergeTextCell_(sid,keep.rowNumber,headers.branchCode,t.branchCode));
    requests.push(mergeTextCell_(sid,keep.rowNumber,headers.shopName,name));
    requests.push({deleteDimension:{range:{sheetId:sid,dimension:'ROWS',startIndex:remove.rowNumber-1,endIndex:remove.rowNumber}}});
    requests.push({appendCells:{sheetId:lid,rows:[{values:[{userEnteredValue:{stringValue:JSON.stringify(receipt)}}]}],fields:'userEnteredValue'}});
    // One Sheets API batch is all-or-nothing: the branch edits, retired row
    // deletion and receipt cannot be partially committed.
    Sheets.Spreadsheets.batchUpdate({requests:requests},ss.getId());
    return {ok:true,receipt:receipt};
  }finally{lock.releaseLock();}
}

function handleRestoreBranch_(request){
  if(!restoreAware_(request))return {ok:false,error:'RESTORE_CLIENT_UPGRADE_REQUIRED'};
  var auth=authorizeMergePin_(request.mergeToken);if(auth)return {ok:false,error:auth};
  if(typeof Sheets==='undefined'||!Sheets.Spreadsheets)return {ok:false,error:'MERGE_SERVICE_NOT_ENABLED'};
  var k=canonicalIdentity_(request.account,request.branchCode),name=mergeName_(k,request.shopName);
  var id=String(request.operationId||''),priorId=String(request.retiredOperationId||'');
  var allowed=['7-ELEVEN','CJ MORE',"LOTUS'S GO FRESH",'MINI BIG C','TOPS','TOPS DAILY','JIFFY','LAWSON'];
  if(!/^[a-f0-9]{64}$/.test(id)||!(/^[a-f0-9]{64}$/).test(priorId)||allowed.indexOf(k.account)<0||
     !/^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$/.test(k.branchCode)||!(/[^0]/).test(k.branchCode)||
     (k.account==='7-ELEVEN'&&!/^[0-9]{5}$/.test(k.branchCode))||!name||name.length>512||name.charAt(0)==='=')throw new Error('INVALID_RESTORE_PLAN');
  var lock=LockService.getScriptLock();lock.waitLock(30000);
  try{
    var sheet=getSheet_(),ss=sheet.getParent(),headers=getHeaderMap_(sheet),events=branchEvents_(ss);
    var prior=retiredMergeKeys_(events)[mergeKey_(k)];
    var matches=findBranchRows_(sheet,headers,k.account,k.branchCode);
    if(matches.length){
      if(matches.length===1&&!prior)return {ok:false,error:'DUPLICATE_BRANCH',item:canonicalItem_(matches[0])};
      return {ok:false,error:'RESTORE_TARGET_CONFLICT'};
    }
    if(!prior||prior.operationId!==priorId)return {ok:false,error:'RESTORE_SYNC_REQUIRED'};
    if(events.some(function(r){return r.operationId===id;}))throw new Error('OPERATION_CONFLICT');
    var ledger=ss.getSheetByName(MERGE_LEDGER_NAME);
    if(!ledger)throw new Error('MERGE_LEDGER_INVALID');
    var item={account:k.account,branchCode:k.branchCode,shopName:name};
    var cells=createRowData_(headers,item).map(function(v){return {userEnteredValue:{stringValue:String(v)}};});
    var event={operationId:id,restored:item,retiredOperationId:priorId};
    Sheets.Spreadsheets.batchUpdate({requests:[
      {appendCells:{sheetId:sheet.getSheetId(),rows:[{values:cells}],fields:'userEnteredValue'}},
      {appendCells:{sheetId:ledger.getSheetId(),rows:[{values:[{userEnteredValue:{stringValue:JSON.stringify(event)}}]}],fields:'userEnteredValue'}}
    ]},ss.getId());
    return {ok:true,item:item};
  }finally{lock.releaseLock();}
}
