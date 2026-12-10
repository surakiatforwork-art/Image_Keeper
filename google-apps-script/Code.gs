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
        return jsonOutput_(buildBranchesResponse_(wantsCanonical_(e && e.parameter)));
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

function buildBranchesResponse_(canonical) {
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

  var rawCount = items.length;
  // Unversioned clients must keep their original local photo keys until upgraded.
  if (canonical) items = canonicalSnapshot_(items);
  return {
    ok: true,
    action: CONFIG.ACTIONS.branches,
    identityVersion: canonical ? 2 : 1,
    accountPolicyVersion: 2,
    rawCount: rawCount,
    spreadsheetName: spreadsheet.getName(),
    sheet: sheet.getName(),
    updatedAt: formatDateTime_(getSpreadsheetLastUpdated_(spreadsheet)),
    count: items.length,
    items: items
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
  return request && String(request.identityVersion) === '2';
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
