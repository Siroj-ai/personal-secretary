import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import vm from "node:vm";

const projectRoot = resolve(import.meta.dirname, "../..");
const bridgeMarkdown = readFileSync(resolve(projectRoot, "docs/APPS_SCRIPT_BRIDGE.md"), "utf8");
const codeBlock = bridgeMarkdown.match(/\x60{3}javascript\s*([\s\S]*?)\x60{3}/);
assert.ok(codeBlock, "Apps Script JavaScript code fence is present");

let lockHeld = false;
let lockAcquisitions = 0;
let lockReleases = 0;

class MockRange {
  constructor(sheet, row, column, rowCount = 1, columnCount = 1) {
    Object.assign(this, { sheet, row, column, rowCount, columnCount });
  }

  getValue() {
    return this.sheet.read(this.row, this.column);
  }

  getValues() {
    return Array.from({ length: this.rowCount }, (_, rowOffset) =>
      Array.from({ length: this.columnCount }, (_, colOffset) =>
        this.sheet.read(this.row + rowOffset, this.column + colOffset)
      )
    );
  }

  getDisplayValue() {
    return this.sheet.display(this.row, this.column);
  }

  getDisplayValues() {
    return this.getValues().map((row, rowOffset) =>
      row.map((value, colOffset) =>
        this.sheet.display(this.row + rowOffset, this.column + colOffset, value)
      )
    );
  }

  getFormula() {
    return this.sheet.formulas.get(String(this.row) + ":" + String(this.column)) || "";
  }

  setValue(value) {
    this.sheet.write(this.row, this.column, value);
    return this;
  }

  setValues(values) {
    values.forEach((row, rowOffset) =>
      row.forEach((value, colOffset) =>
        this.sheet.write(this.row + rowOffset, this.column + colOffset, value)
      )
    );
    return this;
  }

  clearContent() {
    this.sheet.write(this.row, this.column, "");
    return this;
  }
}

class MockSheet {
  constructor(name, rows = []) {
    this.name = name;
    this.rows = rows.map((row) => [...row]);
    this.formulas = new Map();
    this.hidden = false;
  }

  read(row, column) {
    return this.rows[row - 1]?.[column - 1] ?? "";
  }

  write(row, column, value) {
    assert.equal(lockHeld, true, "Cell writes are protected by LockService");
    while (this.rows.length < row) this.rows.push([]);
    while (this.rows[row - 1].length < column) this.rows[row - 1].push("");
    this.rows[row - 1][column - 1] = value;
  }

  display(row, column, existingValue = this.read(row, column)) {
    if (column === 5 && typeof existingValue === "number") {
      return new Intl.NumberFormat("en-US", { minimumFractionDigits: 2 }).format(existingValue);
    }
    return existingValue instanceof Date ? existingValue.toISOString() : String(existingValue ?? "");
  }

  getLastRow() {
    for (let index = this.rows.length - 1; index >= 0; index--) {
      if (this.rows[index].some((value) => value !== "" && value != null)) return index + 1;
    }
    return 0;
  }

  getLastColumn() {
    return Math.max(1, ...this.rows.map((row) => row.length));
  }

  getRange(row, column, rowCount = 1, columnCount = 1) {
    return new MockRange(this, row, column, rowCount, columnCount);
  }

  getDataRange() {
    return this.getRange(1, 1, Math.max(this.getLastRow(), 1), this.getLastColumn());
  }

  appendRow(row) {
    assert.equal(lockHeld, true, "Sheet writes are protected by LockService");
    this.rows.push([...row]);
    return this;
  }

  insertRowsAfter(afterPosition, howMany) {
    assert.equal(lockHeld, true, "Row inserts are protected by LockService");
    const blanks = Array.from({ length: howMany }, () => []);
    this.rows.splice(afterPosition, 0, ...blanks);
    return this;
  }

  hideSheet() {
    this.hidden = true;
    return this;
  }
}

const sheets = new Map([
  [
    "Debit Card",
    new MockSheet("Debit Card", [
      ["Transaction Date", "Description", "Debit", "Credit", "Balance", "Category"],
      ["1/2/2026", "Existing Coffee", "1,000.00", "", "80,093.68", "Food & Dining"],
    ]),
  ],
  ["Split Items", new MockSheet("Split Items", [["Unique ID", "Label", "Amount", "Category"]])],
]);

const spreadsheet = {
  getSheetByName(name) {
    return sheets.get(name) || null;
  },
  insertSheet(name) {
    const sheet = new MockSheet(name);
    sheets.set(name, sheet);
    return sheet;
  },
};

const context = {
  SpreadsheetApp: {
    getActiveSpreadsheet: () => spreadsheet,
    flush: () => {},
  },
  LockService: {
    getScriptLock: () => ({
      waitLock() {
        assert.equal(lockHeld, false, "Lock is acquired once per request");
        lockHeld = true;
        lockAcquisitions++;
      },
      releaseLock() {
        assert.equal(lockHeld, true, "Lock is released after each request");
        lockHeld = false;
        lockReleases++;
      },
    }),
  },
  ContentService: {
    MimeType: { JSON: "application/json" },
    createTextOutput(content) {
      return {
        content,
        setMimeType() {
          return this;
        },
        getContent() {
          return this.content;
        },
      };
    },
  },
  Session: { getScriptTimeZone: () => "Asia/Kathmandu" },
  Utilities: {
    formatDate(date) {
      return date.toISOString().slice(0, 10);
    },
  },
};
vm.runInNewContext(codeBlock[1], context, { filename: "APPS_SCRIPT_BRIDGE.md" });

function post(payload) {
  const response = context.doPost({ postData: { contents: JSON.stringify(payload) } });
  return JSON.parse(response.getContent());
}

function addTransaction(values) {
  return post({ action: "add_transaction", sheetName: "Debit Card", ...values });
}

assert.equal(context.parseSheetNumber(" 80,093.68 "), 80093.68);
assert.equal(context.parseSheetNumber(12.5), 12.5);
assert.equal(context.parseSheetNumber(""), null);
assert.equal(context.parseSheetNumber(null), null);
assert.equal(context.parseSheetNumber("N/A"), null);
assert.equal(context.parseOptionalSheetNumber(null), 0);
assert.equal(context.parseOptionalSheetNumber("  "), 0);
assert.equal(context.parseOptionalSheetNumber("N/A"), null);

const formattedBalanceDuplicate = addTransaction({
  date: "1/2/2026",
  description: "Existing Coffee",
  debit: 1000,
  credit: null,
  balance: 80093.68,
  clientRequestId: "numeric-duplicate",
});
assert.equal(formattedBalanceDuplicate.ok, true);
assert.equal(formattedBalanceDuplicate.message, "Duplicate skipped");
assert.equal("balance" in formattedBalanceDuplicate, false, "Duplicate response may omit balance");
assert.equal(sheets.get("Debit Card").getLastRow(), 2, "Formatted numeric balance does not create a duplicate row");

const formattedBalanceUpdate = post({
  action: "update_transaction",
  sheetName: "Debit Card",
  dateIso: "2026-01-02",
  debit: 1000,
  credit: null,
  balance: 80093.68,
  newDescription: "Updated Existing Coffee",
  newCategory: "Groceries",
});
assert.equal(formattedBalanceUpdate.ok, true, "Update endpoint parses comma-formatted row values");
assert.equal(sheets.get("Debit Card").getRange(2, 2).getValue(), "Updated Existing Coffee");

const appended = addTransaction({
  date: "1/3/2026",
  description: "New Entry",
  debit: 20,
  credit: null,
  balance: 80073.68,
  category: "Food & Dining",
  clientRequestId: "request-1",
});
assert.deepEqual(JSON.parse(JSON.stringify(appended)), { ok: true, message: "Added", balance: 80073.68 });
assert.equal(sheets.get("Debit Card").getLastRow(), 3);

const retriedSameRequest = addTransaction({
  date: "1/4/2026",
  description: "Changed payload on retry",
  debit: 99,
  credit: null,
  balance: 999,
  clientRequestId: "request-1",
});
assert.equal(retriedSameRequest.message, "Duplicate skipped");
assert.equal("balance" in retriedSameRequest, false);
assert.equal(sheets.get("Debit Card").getLastRow(), 3, "Same clientRequestId is idempotent");

const distinctRequest = addTransaction({
  date: "1/4/2026",
  description: "Another Entry",
  debit: 5,
  credit: null,
  balance: 999999,
  clientRequestId: "request-2",
});
assert.equal(distinctRequest.ok, true);
assert.equal(distinctRequest.balance, 80068.68, "Server recalculates balance from the latest numeric cell");
assert.equal(sheets.get("Debit Card").getLastRow(), 4, "Different clientRequestId can append a different transaction");

const blankUnusedDebit = addTransaction({
  date: "1/5/2026",
  description: "Salary credit",
  debit: "",
  credit: 10,
  balance: 80078.68,
  clientRequestId: "request-3",
});
assert.equal(blankUnusedDebit.ok, true, "Blank unused debit defaults to zero");
assert.equal(blankUnusedDebit.balance, 80078.68);

const nonNumericAmount = addTransaction({
  date: "1/6/2026",
  description: "Invalid amount",
  debit: "N/A",
  credit: null,
  balance: 80078.68,
  clientRequestId: "invalid-amount",
});
assert.equal(nonNumericAmount.ok, false, "N/A debit is rejected");
assert.equal(sheets.get("Debit Card").getLastRow(), 5);

const invalidBalanceRow = sheets.get("Debit Card");
invalidBalanceRow.rows[invalidBalanceRow.getLastRow() - 1][4] = "N/A";
const nonNumericPreviousBalance = addTransaction({
  date: "1/7/2026",
  description: "Must not append with invalid balance",
  debit: 1,
  credit: null,
  balance: 80077.68,
  clientRequestId: "invalid-balance",
});
assert.equal(nonNumericPreviousBalance.ok, false, "Column E must contain a finite numeric balance");
assert.equal(invalidBalanceRow.getLastRow(), 5);

const requestLog = sheets.get("_ClientRequestIds");
assert.equal(requestLog.hidden, true, "Private request log is hidden");
assert.ok(requestLog.rows.some((row) => row[0] === "request-1"));
const exported = JSON.parse(context.doGet({}).getContent());
assert.equal("_ClientRequestIds" in exported.data, false, "Private request log is excluded from doGet");

const badJson = JSON.parse(context.doPost({ postData: { contents: "{" } }).getContent());
assert.equal(badJson.ok, false, "Malformed request JSON returns explicit failure");

// Direct Debit Card row-breakdown tests (add_transaction & update_transaction with spill formulas)
const spillSheet = new MockSheet("Debit Card", [
  ["Transaction Date", "Description", "Debit", "Credit", "Balance", "Category", "Unique ID", "Category Override"],
  ["12/24/2026", "Pathao", 82.4, "", 5631.84, "Transportation", "TXN-0001", "Transportation"],
  ["12/24/2026", "1710017504682", 1675, "", 3956.84, "Split", "TXN-0002", ""],
  ["12/25/2026", "Future Coffee", 156.84, "", 3800.0, "Food & Dining", "TXN-0003", "Food & Dining"],
]);
spillSheet.formulas.set("2:6", "=MAP(A2:A, B2:B, LAMBDA(a, b, a))");
const splitTab = new MockSheet("Split Items", [
  ["Unique ID", "Date", "Orig Desc", "Orig Debit", "Item", "Amount", "Category", "Total", "Status"],
  ["TXN-0002", "", "", "", "Old Item", 1675, "Other", "", ""],
  ["TXN-0003", "", "", "", "Later Historical Split", 156.84, "Food & Dining", "", ""],
]);
sheets.set("Debit Card", spillSheet);
sheets.set("Split Items", splitTab);

const expandedUpdate = post({
  action: "update_transaction",
  sheetName: "Debit Card",
  dateIso: "2026-12-24",
  debit: 1675,
  credit: 0,
  balance: 3956.84,
  newDescription: "1710017504682",
  newCategory: "Other",
  expandRows: true,
  splits: [
    { label: "Khukuri Rum", amount: 1145, category: "Alcohol" },
    { label: "Chicken Soup", amount: 100, category: "Food & Dining" },
    { label: "Cigarette", amount: 140, category: "Cigarette" },
    { label: "Mustang", amount: 290, category: "Alcohol" },
  ],
});
assert.equal(expandedUpdate.ok, true, "update_transaction expands bulk debit directly into Debit Card rows");
assert.equal(expandedUpdate.expandedRows, 4);
assert.equal(spillSheet.getLastRow(), 7, "Inserted 3 additional rows directly below row 3");
assert.equal(spillSheet.read(3, 2), "Khukuri Rum");
assert.equal(spillSheet.read(3, 5), 4486.84);
assert.equal(spillSheet.read(3, 8), "Alcohol");
assert.equal(spillSheet.read(4, 2), "Chicken Soup");
assert.equal(spillSheet.read(4, 5), 4386.84);
assert.equal(spillSheet.read(4, 8), "Food & Dining");
assert.equal(spillSheet.read(5, 2), "Cigarette");
assert.equal(spillSheet.read(5, 5), 4246.84);
assert.equal(spillSheet.read(5, 8), "Cigarette");
assert.equal(spillSheet.read(6, 2), "Mustang");
assert.equal(spillSheet.read(6, 5), 3956.84);
assert.equal(spillSheet.read(6, 8), "Alcohol");
assert.equal(spillSheet.read(7, 2), "Future Coffee", "Subsequent row stays intact");
assert.equal(spillSheet.read(7, 5), 3800.0, "Subsequent running balance stays untouched");
assert.equal(splitTab.read(2, 1), "TXN-0006", "Later Split Items TXN ID shifted by +3 after row insert");

const expandedAdd = addTransaction({
  date: "12/26/2026",
  description: "Mart Run",
  debit: 500,
  credit: null,
  balance: 3300,
  category: "Groceries",
  clientRequestId: "split-add-1",
  expandRows: true,
  splits: [
    { label: "Eggs", amount: 300, category: "Groceries" },
    { label: "Tea", amount: 120, category: "Food & Dining" },
  ],
});
assert.equal(expandedAdd.ok, true, "add_transaction expands bulk splits plus remainder into Debit Card rows");
assert.equal(expandedAdd.expandedRows, 3);
assert.equal(expandedAdd.balance, 3300);
assert.equal(spillSheet.read(8, 2), "Eggs");
assert.equal(spillSheet.read(8, 5), 3500);
assert.equal(spillSheet.read(9, 2), "Tea");
assert.equal(spillSheet.read(9, 5), 3380);
assert.equal(spillSheet.read(10, 2), "Mart Run (remainder)");
assert.equal(spillSheet.read(10, 3), 80);
assert.equal(spillSheet.read(10, 5), 3300);
assert.equal(spillSheet.read(10, 8), "Groceries");

const overAllocated = addTransaction({
  date: "12/26/2026",
  description: "Invalid Over Split",
  debit: 100,
  credit: null,
  balance: 3200,
  clientRequestId: "split-over-1",
  expandRows: true,
  splits: [{ label: "Too Much", amount: 150, category: "Other" }],
});
assert.equal(overAllocated.ok, false, "Over-allocated splits are rejected");

assert.equal(lockAcquisitions, lockReleases, "Every acquired lock is released");
assert.equal(lockHeld, false);

console.log("Apps Script bridge Node tests passed: formatted and optional numbers, duplicate/idempotency, direct split row breakdown, private log, and lock lifecycle.");
