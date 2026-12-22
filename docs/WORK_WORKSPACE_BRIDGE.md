# Work Workspace Google Apps Script Bridge (Docs, Sheets & Projects)

This optional Google Apps Script Web App lets **Personal Secretary** read your recently edited **Google Docs** and **Google Sheets** from a single chosen Work folder in Google Drive, and sync your **`Work Projects`** sheet (completion %, pending items, revenue, direct cost, net profit, and gross margin %).

## Setup (3 minutes)

1. Create (or open) a Google Sheet named **`Work Projects`** inside your Work folder in Google Drive.
2. Open **Extensions → Apps Script**, paste the code below, and replace `DEFAULT_WORK_FOLDER_ID` with your Google Drive Work folder ID *(the ID after `/folders/` in your Drive URL)*.
3. Click **Deploy → New deployment → Web app**:
   - **Execute as:** `Me`
   - **Who has access:** `Anyone` *(only this private URL grants access; keep it out of public repos)*.
4. Copy the Web App URL (`https://script.google.com/macros/s/.../exec`) into **Personal Secretary → Health → Secretary Setup → Work Workspace (Docs & Sheets)** and tap **Save & Sync Work**.

> **Privacy Scope:** This script only reads files inside the single folder ID you specify (up to the 25 most recently modified Google Docs and Sheets, truncated to short text previews). It never scans unrelated Drive folders.

```javascript
const DEFAULT_WORK_FOLDER_ID = ""; // Paste your Google Drive Work folder ID here
const MAX_DOCS_TO_SCAN = 25;
const MAX_SNIPPET_CHARS = 1200;
const PROJECTS_SHEET_NAME = "Work Projects";

function doGet(e) {
  const action = (e && e.parameter && e.parameter.action) || "work_bootstrap";
  if (action !== "work_bootstrap") {
    return jsonResponse({ ok: false, error: "Unsupported action: " + action });
  }
  const folderId = ((e && e.parameter && e.parameter.folderId) || DEFAULT_WORK_FOLDER_ID || "").trim();
  const projects = readWorkProjects();
  const documents = folderId ? scanWorkFolderDocuments(folderId) : [];
  return jsonResponse({
    ok: true,
    projects: projects,
    documents: documents
  });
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
    lock.waitLock(25000);
  } catch (err) {
    return jsonResponse({ ok: false, error: "Could not acquire script lock" });
  }
  try {
    if (payload.action === "upsert_work_project") {
      return jsonResponse(upsertWorkProjectLocked(payload));
    }
    return jsonResponse({ ok: false, error: "Unsupported action" });
  } catch (err) {
    return jsonResponse({ ok: false, error: String((err && err.message) || err) });
  } finally {
    lock.releaseLock();
  }
}

function jsonResponse(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

function getOrCreateProjectsSheet() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let sh = ss.getSheetByName(PROJECTS_SHEET_NAME);
  if (!sh) {
    sh = ss.insertSheet(PROJECTS_SHEET_NAME);
    sh.appendRow([
      "ID", "Project Name", "Client", "Category", "Status",
      "Completion %", "Pending Items", "Revenue", "Direct Cost",
      "Net Profit", "Margin %", "Start Date", "Due Date", "Linked URL", "Notes"
    ]);
  }
  return sh;
}

function readWorkProjects() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sh = ss.getSheetByName(PROJECTS_SHEET_NAME);
  if (!sh || sh.getLastRow() < 2) return [];
  const rows = sh.getDataRange().getDisplayValues();
  const out = [];
  for (let i = 1; i < rows.length; i++) {
    const r = rows[i];
    const name = String(r[1] || "").trim();
    if (!name) continue;
    out.push({
      id: String(r[0] || ("wp_sheet_" + i)).trim(),
      name: name,
      clientOrOrg: String(r[2] || "").trim(),
      category: String(r[3] || "Client Work").trim(),
      status: String(r[4] || "In Progress").trim(),
      completionPercent: Number(String(r[5] || "0").replace(/[^0-9.-]/g, "")) || 0,
      pendingItems: String(r[6] || "").trim(),
      estimatedRevenue: Number(String(r[7] || "0").replace(/[^0-9.-]/g, "")) || 0,
      directCost: Number(String(r[8] || "0").replace(/[^0-9.-]/g, "")) || 0,
      startDateIso: String(r[11] || "").trim(),
      dueDateIso: String(r[12] || "").trim(),
      linkedUrl: String(r[13] || "").trim(),
      notes: String(r[14] || "").trim()
    });
  }
  return out;
}

function upsertWorkProjectLocked(p) {
  const sh = getOrCreateProjectsSheet();
  const id = String(p.id || "").trim();
  const name = String(p.name || "").trim();
  if (!name) return { ok: false, error: "Project name is required" };

  const revenue = Number(p.estimatedRevenue) || 0;
  const cost = Number(p.directCost) || 0;
  const profit = Math.round((revenue - cost) * 100) / 100;
  const margin = revenue > 0 ? Math.round((profit / revenue) * 10000) / 100 : 0;

  const rowValues = [
    id || ("wp_" + Date.now()),
    name,
    String(p.clientOrOrg || ""),
    String(p.category || "Client Work"),
    String(p.status || "In Progress"),
    Number(p.completionPercent) || 0,
    String(p.pendingItems || ""),
    revenue,
    cost,
    profit,
    margin,
    String(p.startDateIso || ""),
    String(p.dueDateIso || ""),
    String(p.linkedUrl || ""),
    String(p.notes || "")
  ];

  const lastRow = sh.getLastRow();
  let targetRow = -1;
  if (lastRow >= 2) {
    const idsAndNames = sh.getRange(2, 1, lastRow - 1, 2).getDisplayValues();
    for (let i = 0; i < idsAndNames.length; i++) {
      const rowId = String(idsAndNames[i][0] || "").trim();
      const rowName = String(idsAndNames[i][1] || "").trim().toLowerCase();
      if ((id && rowId === id) || rowName === name.toLowerCase()) {
        targetRow = i + 2;
        break;
      }
    }
  }

  if (targetRow >= 2) {
    sh.getRange(targetRow, 1, 1, rowValues.length).setValues([rowValues]);
    return { ok: true, message: "Updated '" + name + "' in Work Projects sheet" };
  }
  sh.appendRow(rowValues);
  return { ok: true, message: "Added '" + name + "' to Work Projects sheet" };
}

function scanWorkFolderDocuments(folderId) {
  const folder = DriveApp.getFolderById(folderId);
  const folderName = folder.getName();
  const collected = [];
  collectFolderFiles(folder, folderName, collected, 0);

  collected.sort((a, b) => b.updatedMs - a.updatedMs);
  return collected.slice(0, MAX_DOCS_TO_SCAN).map((item) => ({
    id: item.id,
    title: item.title,
    mimeType: item.mimeType,
    url: item.url,
    folderName: item.folderName,
    lastModifiedIso: Utilities.formatDate(new Date(item.updatedMs), Session.getScriptTimeZone(), "yyyy-MM-dd"),
    snippet: extractDocumentSnippet(item.id, item.mimeType)
  }));
}

function collectFolderFiles(folder, folderLabel, out, depth) {
  const files = folder.getFiles();
  while (files.hasNext() && out.length < 80) {
    const f = files.next();
    if (f.isTrashed()) continue;
    const mime = f.getMimeType();
    if (mime !== MimeType.GOOGLE_DOCS && mime !== MimeType.GOOGLE_SHEETS) continue;
    out.push({
      id: f.getId(),
      title: f.getName(),
      mimeType: mime,
      url: f.getUrl(),
      folderName: folderLabel,
      updatedMs: f.getLastUpdated().getTime()
    });
  }
  if (depth < 1) {
    const subs = folder.getFolders();
    while (subs.hasNext() && out.length < 80) {
      const sub = subs.next();
      if (!sub.isTrashed()) {
        collectFolderFiles(sub, folderLabel + "/" + sub.getName(), out, depth + 1);
      }
    }
  }
}

function extractDocumentSnippet(fileId, mimeType) {
  try {
    if (mimeType === MimeType.GOOGLE_DOCS) {
      const doc = DocumentApp.openById(fileId);
      const text = doc.getBody().getText().replace(/\s+/g, " ").trim();
      return text.slice(0, MAX_SNIPPET_CHARS);
    }
    if (mimeType === MimeType.GOOGLE_SHEETS) {
      const ss = SpreadsheetApp.openById(fileId);
      const sheets = ss.getSheets().slice(0, 2);
      const parts = [];
      for (let s = 0; s < sheets.length; s++) {
        const sh = sheets[s];
        const maxRows = Math.min(sh.getLastRow(), 8);
        const maxCols = Math.min(sh.getLastColumn(), 8);
        if (maxRows <= 0 || maxCols <= 0) continue;
        const vals = sh.getRange(1, 1, maxRows, maxCols).getDisplayValues();
        const rowsText = vals
          .map((r) => r.map((c) => String(c || "").trim()).filter(Boolean).join(" | "))
          .filter(Boolean)
          .join(" ; ");
        if (rowsText) parts.push("[" + sh.getName() + "] " + rowsText);
      }
      return parts.join(" || ").slice(0, MAX_SNIPPET_CHARS);
    }
  } catch (err) {
    return "Preview unavailable: " + String(err.message || err);
  }
  return "";
}
```
