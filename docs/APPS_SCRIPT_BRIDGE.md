# Day Book Google Apps Script Bridge (Idempotent Version)

Your **Personal Secretary** app works directly with the same Google Apps Script Web App schema used by `DayBookTracker` (`?action=bootstrap` and `POST` `add_transaction`).

To prevent duplicate rows from ever accumulating again, you can deploy or update your `Day Book` Apps Script with the idempotent snippet below:

This example serializes both write endpoints with `LockService`, calculates each new running balance from the latest numeric Column E cell, and stores `clientRequestId` values in a hidden `_ClientRequestIds` sheet. The bootstrap endpoint exports only its named public sheets, so that private request log is not returned by `doGet`. The duplicate-response `balance` is intentionally optional; clients should use their freshly refreshed balance when a legacy or duplicate response omits it.

```javascript
function doGet(e) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sheets = [
    "Debit Card",
    "Credit Card",
    "Social Security Fund",
    "Earnings vs Salary",
    "Abbreviations",
    "Split Items"
  ];
  const data = {};
  sheets.forEach((name) => {
    const sh = ss.getSheetByName(name);
    if (sh) {
      let rows = sh.getDataRange().getDisplayValues();
      if (name === "Split Items") {
        rows = rows.filter((r, idx) => idx === 0 || String(r[0] || "").trim() !== "");
      }
      data[name] = rows;
    }
  });
  return ContentService.createTextOutput(JSON.stringify({ ok: true, data }))
    .setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  let payload;
  try {
    payload = JSON.parse((e && e.postData && e.postData.contents) || "{}");
  } catch (err) {
    return jsonResponse({ ok: false, error: "Invalid JSON request body" });
  }
  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(30000);
  } catch (err) {
    return jsonResponse({ ok: false, error: "Could not acquire the Day Book write lock" });
  }
  try {
    if (payload.action === "update_transaction") {
      return jsonResponse(updateTransaction(payload));
    }
    if (payload.action !== "add_transaction") {
      return jsonResponse({ ok: false, error: "Unsupported action" });
    }
    return jsonResponse(addTransactionLocked(payload));
  } catch (err) {
    return jsonResponse({ ok: false, error: String((err && err.message) || err) });
  } finally {
    lock.releaseLock();
  }
}

function jsonResponse(value) {
  return ContentService.createTextOutput(JSON.stringify(value))
    .setMimeType(ContentService.MimeType.JSON);
}

function parseSheetNumber(value) {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (value == null) return null;
  const text = String(value).trim();
  if (!text || /^n\/a$/i.test(text)) return null;
  const parsed = Number(text.replace(/[,\s]/g, ""));
  return Number.isFinite(parsed) ? parsed : null;
}

function parseOptionalSheetNumber(value) {
  if (value == null || String(value).trim() === "") return 0;
  return parseSheetNumber(value);
}

function addTransactionLocked(payload) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sh = ss.getSheetByName(payload.sheetName || "Debit Card");
  if (!sh) {
    return { ok: false, error: "Sheet not found" };
  }

  const clientRequestId = String(payload.clientRequestId || "").trim();
  const requestLog = clientRequestId ? getClientRequestLog(ss) : null;
  if (clientRequestId && hasClientRequestId(requestLog, clientRequestId)) {
    // Keep balance absent for duplicate responses; older live bridges use this shape.
    return { ok: true, message: "Duplicate skipped" };
  }

  // Fallback idempotency guard for callers without a request ID. Compare the balance as
  // a number from the cell value so display formatting (for example, "1,234.50") is irrelevant.
  const lastRow = sh.getLastRow();
  const requestedBalance = parseSheetNumber(payload.balance);
  if (requestedBalance === null) {
    return { ok: false, error: "Transaction balance must be a finite number" };
  }
  if (lastRow >= 2) {
    const prevDate = String(sh.getRange(lastRow, 1).getDisplayValue() || "").trim();
    const prevDescription = String(sh.getRange(lastRow, 2).getDisplayValue() || "").trim();
    const prevBalance = parseSheetNumber(sh.getRange(lastRow, 5).getValue());
    if (
      prevDate === String(payload.date || "").trim() &&
      prevDescription === String(payload.description || "").trim() &&
      prevBalance !== null &&
      Math.abs(prevBalance - requestedBalance) < 0.01
    ) {
      if (clientRequestId) recordClientRequestId(requestLog, clientRequestId, payload.sheetName || "Debit Card", lastRow);
      return { ok: true, message: "Duplicate skipped" };
    }
  }

  // Calculate the new running balance from the latest numeric cell while the script lock is held.
  const previousBalance = lastRow >= 2 ? parseSheetNumber(sh.getRange(lastRow, 5).getValue()) : 0;
  const debit = parseOptionalSheetNumber(payload.debit);
  const credit = parseOptionalSheetNumber(payload.credit);
  if (previousBalance === null || debit === null || credit === null) {
    return { ok: false, error: "Could not calculate a numeric running balance" };
  }
  const serverBalance = Math.round((previousBalance - debit + credit) * 100) / 100;

  const usesSpillCat = hasSpillCategoryFormula(sh);
  const hasSplits = Array.isArray(payload.splits) && payload.splits.length > 0;
  const expandRows = payload.expandRows !== false;
  if (hasSplits && debit > 0 && expandRows) {
    const breakdown = buildExpandedDebitItems(
      debit,
      payload.description || "",
      payload.category || "",
      payload.splits
    );
    if (breakdown.error) {
      return { ok: false, error: breakdown.error };
    }
    const items = breakdown.items;
    let runningBalance = previousBalance;
    let firstInsertedRow = -1;
    for (let idx = 0; idx < items.length; idx++) {
      const item = items[idx];
      runningBalance = idx === items.length - 1
        ? serverBalance
        : Math.round((runningBalance - item.amount) * 100) / 100;
      if (usesSpillCat) {
        sh.appendRow([payload.date || "", item.label, item.amount, "", runningBalance]);
        const rowNum = sh.getLastRow();
        if (firstInsertedRow < 0) firstInsertedRow = rowNum;
        if (item.category) sh.getRange(rowNum, 8).setValue(item.category);
      } else {
        sh.appendRow([payload.date || "", item.label, item.amount, "", runningBalance, item.category || ""]);
        if (firstInsertedRow < 0) firstInsertedRow = sh.getLastRow();
      }
    }
    const newRow = sh.getLastRow();
    if (clientRequestId) recordClientRequestId(requestLog, clientRequestId, payload.sheetName || "Debit Card", firstInsertedRow > 0 ? firstInsertedRow : newRow);
    const actualBalance = parseSheetNumber(sh.getRange(newRow, 5).getValue());
    return {
      ok: true,
      message: "Added " + items.length + " itemized rows",
      expandedRows: items.length,
      balance: actualBalance !== null ? actualBalance : serverBalance
    };
  }

  if (usesSpillCat) {
    sh.appendRow([
      payload.date || "",
      payload.description || "",
      payload.debit != null ? payload.debit : "",
      payload.credit != null ? payload.credit : "",
      serverBalance
    ]);
    const newRowNum = sh.getLastRow();
    if (hasSplits) {
      SpreadsheetApp.flush();
      const uniqueId = String(sh.getRange(newRowNum, 7).getDisplayValue() || "").trim()
        || ("TXN-" + String(newRowNum - 1).padStart(4, "0"));
      syncSplitItemsForUniqueId(ss, uniqueId, payload.splits);
    } else if (payload.category) {
      sh.getRange(newRowNum, 8).setValue(String(payload.category).trim());
    }
  } else {
    sh.appendRow([
      payload.date || "",
      payload.description || "",
      payload.debit != null ? payload.debit : "",
      payload.credit != null ? payload.credit : "",
      serverBalance,
      payload.category || ""
    ]);
  }

  const newRow = sh.getLastRow();
  if (clientRequestId) recordClientRequestId(requestLog, clientRequestId, payload.sheetName || "Debit Card", newRow);
  const actualBalance = parseSheetNumber(sh.getRange(newRow, 5).getValue());
  return {
    ok: true,
    message: "Added",
    balance: actualBalance !== null ? actualBalance : serverBalance
  };
}

function getClientRequestLog(ss) {
  let sh = ss.getSheetByName("_ClientRequestIds");
  if (!sh) {
    sh = ss.insertSheet("_ClientRequestIds");
    sh.appendRow(["Client Request ID", "Sheet Name", "Row", "Created At"]);
    sh.hideSheet();
  } else if (sh.getLastRow() === 0) {
    sh.appendRow(["Client Request ID", "Sheet Name", "Row", "Created At"]);
  }
  return sh;
}

function hasClientRequestId(sh, requestId) {
  const lastRow = sh.getLastRow();
  if (lastRow < 2) return false;
  return sh.getRange(2, 1, lastRow - 1, 1).getValues()
    .some((row) => String(row[0] || "").trim() === requestId);
}

function recordClientRequestId(sh, requestId, sheetName, rowNumber) {
  if (!sh || !requestId) return;
  sh.appendRow([requestId, sheetName, rowNumber, new Date()]);
}

function hasSpillCategoryFormula(sh) {
  const f2 = String(sh.getRange(2, 6).getFormula() || "").trim();
  return /^=\s*(MAP|ARRAYFORMULA)\b/i.test(f2);
}

function buildExpandedDebitItems(totalDebit, baseDesc, fallbackCat, rawSplits) {
  const cleanSplits = Array.isArray(rawSplits)
    ? rawSplits
        .map((s) => ({
          label: String((s && s.label) || "").trim(),
          category: String((s && s.category) || "Other").trim() || "Other",
          amount: Math.round(Number((s && s.amount) || 0) * 100) / 100
        }))
        .filter((s) => Number.isFinite(s.amount) && s.amount > 0)
    : [];
  if (cleanSplits.length === 0) {
    return { error: "At least one split item with a positive amount is required" };
  }
  const allocated = Math.round(cleanSplits.reduce((acc, s) => acc + s.amount, 0) * 100) / 100;
  if (allocated > totalDebit + 0.01) {
    return { error: "Split items (" + allocated + ") exceed transaction debit (" + totalDebit + ")" };
  }
  const items = cleanSplits.map((s) => ({
    label: s.label || s.category,
    amount: s.amount,
    category: s.category
  }));
  const remainder = Math.round((totalDebit - allocated) * 100) / 100;
  if (remainder >= 0.01) {
    const cleanFallback = String(fallbackCat || "").trim();
    const dominantCat = cleanFallback && !/^(uncategorized|split)$/i.test(cleanFallback)
      ? cleanFallback
      : items[0].category;
    const remLabel = (String(baseDesc || "").trim() || "Bulk purchase") + " (remainder)";
    items.push({ label: remLabel, amount: remainder, category: dominantCat });
  }
  return { items };
}

function shiftSplitItemIdsAfterRow(ss, afterSheetRow, deltaRows) {
  if (!deltaRows || deltaRows <= 0) return;
  const splitSheet = ss.getSheetByName("Split Items");
  if (!splitSheet) return;
  const lastRow = splitSheet.getLastRow();
  if (lastRow < 2) return;
  const thresholdTxnNum = afterSheetRow - 1;
  const colA = splitSheet.getRange(2, 1, lastRow - 1, 1).getValues();
  let changed = false;
  for (let i = 0; i < colA.length; i++) {
    const raw = String(colA[i][0] || "").trim();
    const m = raw.match(/^TXN-(\d+)$/i);
    if (m) {
      const num = parseInt(m[1], 10);
      if (num > thresholdTxnNum) {
        colA[i][0] = "TXN-" + String(num + deltaRows).padStart(4, "0");
        changed = true;
      }
    }
  }
  if (changed) {
    splitSheet.getRange(2, 1, lastRow - 1, 1).setValues(colA);
  }
}

// Formula-safe Split Items sync: rewrites only Col A and Cols E:G so Row 2 ARRAYFORMULAs in B/C/D/H/I stay intact.
function syncSplitItemsForUniqueId(ss, uniqueId, splits) {
  const splitSheet = ss.getSheetByName("Split Items");
  if (!splitSheet || !uniqueId) return 0;
  const cleanId = String(uniqueId).trim();
  if (!cleanId) return 0;

  const cleanSplits = Array.isArray(splits)
    ? splits
        .map((s) => ({
          label: String((s && s.label) || "").trim(),
          category: String((s && s.category) || "Other").trim() || "Other",
          amount: Number((s && s.amount) || 0)
        }))
        .filter((s) => s.amount > 0)
    : [];

  const lastRow = Math.max(splitSheet.getLastRow(), 2);
  const readCount = Math.max(lastRow - 1, 1);
  const colA = splitSheet.getRange(2, 1, readCount, 1).getValues();
  const colEFG = splitSheet.getRange(2, 5, readCount, 3).getValues();

  const keptA = [];
  const keptEFG = [];
  for (let i = 0; i < readCount; i++) {
    const rowId = String(colA[i][0] || "").trim();
    if (!rowId || rowId === cleanId) continue;
    keptA.push([rowId]);
    keptEFG.push([colEFG[i][0], colEFG[i][1], colEFG[i][2]]);
  }

  cleanSplits.forEach((s) => {
    keptA.push([cleanId]);
    keptEFG.push([s.label || s.category, s.amount, s.category]);
  });

  const writeCount = Math.max(readCount, keptA.length, 1);
  while (keptA.length < writeCount) {
    keptA.push([""]);
    keptEFG.push(["", "", ""]);
  }

  splitSheet.getRange(2, 1, writeCount, 1).setValues(keptA);
  splitSheet.getRange(2, 5, writeCount, 3).setValues(keptEFG);
  return cleanSplits.length;
}

function updateTransaction(payload) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sh = ss.getSheetByName(payload.sheetName || "Debit Card");
  if (!sh) return { ok: false, error: "Sheet not found" };
  const lastRow = sh.getLastRow();
  if (lastRow < 2) return { ok: false, error: "No rows to update" };

  const targetDate = String(payload.dateIso || "").trim();
  const targetDebit = parseOptionalSheetNumber(payload.debit);
  const targetCredit = parseOptionalSheetNumber(payload.credit);
  const targetBalance = parseSheetNumber(payload.balance);
  if (targetDebit === null || targetCredit === null || targetBalance === null) {
    return { ok: false, error: "Update amounts and balance must be finite numbers" };
  }
  const newDesc = String(payload.newDescription || "").trim();
  const newCat = String(payload.newCategory || "").trim();
  const tz = Session.getScriptTimeZone();
  const usesSpillCat = hasSpillCategoryFormula(sh);
  const syncSplits = Boolean(payload.syncSplits) || (Array.isArray(payload.splits) && payload.splits.length > 0);
  const hasSplits = Array.isArray(payload.splits) && payload.splits.length > 0;
  const expandRows = payload.expandRows !== false;

  const numCols = Math.max(sh.getLastColumn(), 6);
  const values = sh.getRange(2, 1, lastRow - 1, numCols).getValues();
  let updatedCount = 0;
  let totalExpandedRows = 0;

  // Iterate bottom-to-top so inserting expanded rows never shifts unvisited row indices.
  for (let i = values.length - 1; i >= 0; i--) {
    const row = values[i];
    let rowDate = "";
    if (row[0] instanceof Date) {
      rowDate = Utilities.formatDate(row[0], tz, "yyyy-MM-dd");
    } else {
      const s = String(row[0] || "").trim();
      const m = s.match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
      rowDate = m ? (m[3] + "-" + m[1].padStart(2, "0") + "-" + m[2].padStart(2, "0")) : s.slice(0, 10);
    }
    const rDeb = parseOptionalSheetNumber(row[2]);
    const rCred = parseOptionalSheetNumber(row[3]);
    const rBal = parseSheetNumber(row[4]);
    if (rDeb === null || rCred === null || rBal === null) continue;

    if (
      rowDate === targetDate &&
      Math.abs(rDeb - targetDebit) < 0.01 &&
      Math.abs(rCred - targetCredit) < 0.01 &&
      Math.abs(rBal - targetBalance) < 0.01
    ) {
      const sheetRowNum = i + 2;
      if (hasSplits && targetDebit > 0 && expandRows) {
        const breakdown = buildExpandedDebitItems(
          targetDebit,
          newDesc || String(row[1] || ""),
          newCat,
          payload.splits
        );
        if (breakdown.error) {
          return { ok: false, error: breakdown.error };
        }
        const items = breakdown.items;
        const oldUniqueId = String(sh.getRange(sheetRowNum, 7).getDisplayValue() || "").trim()
          || ("TXN-" + String(sheetRowNum - 1).padStart(4, "0"));
        syncSplitItemsForUniqueId(ss, oldUniqueId, []);

        if (items.length > 1) {
          sh.insertRowsAfter(sheetRowNum, items.length - 1);
          shiftSplitItemIdsAfterRow(ss, sheetRowNum, items.length - 1);
        }

        let runningBalance = Math.round((targetBalance + targetDebit - targetCredit) * 100) / 100;
        const rowValuesAE = [];
        const rowCats = [];
        for (let idx = 0; idx < items.length; idx++) {
          const item = items[idx];
          runningBalance = idx === items.length - 1
            ? targetBalance
            : Math.round((runningBalance - item.amount) * 100) / 100;
          rowValuesAE.push([row[0], item.label, item.amount, "", runningBalance]);
          rowCats.push([item.category]);
        }
        sh.getRange(sheetRowNum, 1, items.length, 5).setValues(rowValuesAE);
        sh.getRange(sheetRowNum, usesSpillCat ? 8 : 6, items.length, 1).setValues(rowCats);
        totalExpandedRows += items.length;
        updatedCount++;
      } else {
        if (newDesc) sh.getRange(sheetRowNum, 2).setValue(newDesc);
        if (usesSpillCat && syncSplits) {
          const uniqueId = String(sh.getRange(sheetRowNum, 7).getDisplayValue() || "").trim()
            || ("TXN-" + String(sheetRowNum - 1).padStart(4, "0"));
          syncSplitItemsForUniqueId(ss, uniqueId, hasSplits ? payload.splits : []);
          if (hasSplits) {
            sh.getRange(sheetRowNum, 8).clearContent();
          } else if (newCat) {
            sh.getRange(sheetRowNum, 8).setValue(newCat);
          }
        } else if (newCat) {
          sh.getRange(sheetRowNum, usesSpillCat ? 8 : 6).setValue(newCat);
        }
        updatedCount++;
      }
    }
  }
  if (updatedCount === 0) return { ok: false, error: "Matching transaction row not found" };
  if (totalExpandedRows > 0) {
    return {
      ok: true,
      updatedRows: updatedCount,
      expandedRows: totalExpandedRows,
      message: "Broken down into " + totalExpandedRows + " itemized row(s) in Google Sheets"
    };
  }
  return { ok: true, updatedRows: updatedCount, message: "Updated " + updatedCount + " row(s) in Google Sheets" };
}
```
