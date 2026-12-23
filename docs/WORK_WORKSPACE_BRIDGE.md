# Work Workspace Google Apps Script Bridge (Docs, Sheets & Projects)

This optional Google Apps Script Web App lets **Personal Secretary** read your recently edited **Google Docs** and **Google Sheets** across Google Drive (or inside one chosen Work folder), and sync your **`Work Projects`** sheet (completion %, pending items, revenue, direct cost, net profit, and gross margin %).

## Setup (3 minutes)

1. Create (or open) a Google Sheet named **`Work Projects`** in Google Drive.
2. Open **Extensions → Apps Script**, paste the code below. Leave `DEFAULT_WORK_FOLDER_ID = ""` to automatically sync your 25 most recently edited Google Docs & Sheets across Drive, or paste a single Drive folder ID *(after `/folders/` in your Drive URL)* to limit scanning to that folder only.
3. Click **Deploy → New deployment → Web app**:
   - **Execute as:** `Me`
   - **Who has access:** `Anyone` *(only this private URL grants access; keep it out of public repos)*.
4. Copy the Web App URL (`https://script.google.com/macros/s/.../exec`) into **Personal Secretary → Health → Setup → Work Workspace (Google Docs & Sheets)** and tap **Save & Sync Work**.

> **Privacy Scope:** When `DEFAULT_WORK_FOLDER_ID` (or the app's Folder ID field) is set, the script only reads files inside that single folder. When left blank, it scans your 25 most recently modified Google Docs & Sheets in Drive (short text/table previews only, with a 45-second execution guard).

```javascript
const DEFAULT_WORK_FOLDER_ID = ""; // Leave blank for 25 most recent Docs & Sheets across Drive, or paste a Drive folder ID
const MAX_DOCS_TO_SCAN = 25;
const MAX_CANDIDATES_TO_CHECK = 150;
const MAX_SNIPPET_CHARS = 1200;
const MAX_SCAN_ELAPSED_MS = 45000;
const PROJECTS_SHEET_NAME = "Work Projects";

function doGet(e) {
  const action = (e && e.parameter && e.parameter.action) || "work_bootstrap";
  if (action !== "work_bootstrap") {
    return jsonResponse({ ok: false, error: "Unsupported action: " + action });
  }
  const folderId = ((e && e.parameter && e.parameter.folderId) || DEFAULT_WORK_FOLDER_ID || "").trim();
  const projects = readWorkProjects();
  const documents = folderId ? scanWorkFolderDocuments(folderId) : scanAllRecentDriveDocuments();
  return jsonResponse({
    ok: true,
    scope: folderId ? "folder" : "all_drive",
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

function scanAllRecentDriveDocuments() {
  const startedMs = Date.now();
  const activeSsId = safeActiveSpreadsheetId();
  const seen = {};
  const collected = [];

  const cutoff = new Date(Date.now() - 180 * 24 * 60 * 60 * 1000);
  const cutoffIso = Utilities.formatDate(cutoff, "GMT", "yyyy-MM-dd'T'HH:mm:ss");
  const mimeClause = "(mimeType = '" + MimeType.GOOGLE_DOCS + "' or mimeType = '" + MimeType.GOOGLE_SHEETS + "')";

  collectSearchResults("trashed = false and " + mimeClause + " and modifiedDate > '" + cutoffIso + "'", activeSsId, seen, collected);
  if (collected.length < MAX_DOCS_TO_SCAN) {
    collectSearchResults("trashed = false and " + mimeClause, activeSsId, seen, collected);
  }

  collected.sort((a, b) => b.updatedMs - a.updatedMs);
  return buildDocumentSummaries(collected.slice(0, MAX_DOCS_TO_SCAN), startedMs);
}

function collectSearchResults(query, skipId, seen, out) {
  const files = DriveApp.searchFiles(query);
  while (files.hasNext() && out.length < MAX_CANDIDATES_TO_CHECK) {
    const f = files.next();
    const fid = f.getId();
    if (fid === skipId || seen[fid]) continue;
    seen[fid] = true;
    let folderLabel = "My Drive";
    try {
      const parents = f.getParents();
      if (parents.hasNext()) {
        folderLabel = parents.next().getName();
      }
    } catch (err) {
      folderLabel = "Shared / Drive";
    }
    out.push({
      id: fid,
      title: f.getName(),
      mimeType: f.getMimeType(),
      url: f.getUrl(),
      folderName: folderLabel,
      updatedMs: f.getLastUpdated().getTime()
    });
  }
}

function safeActiveSpreadsheetId() {
  try {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    return ss ? ss.getId() : "";
  } catch (err) {
    return "";
  }
}

function scanWorkFolderDocuments(folderId) {
  const startedMs = Date.now();
  const activeSsId = safeActiveSpreadsheetId();
  const folder = DriveApp.getFolderById(folderId);
  const folderName = folder.getName();
  const collected = [];
  collectFolderFiles(folder, folderName, activeSsId, collected, 0);

  collected.sort((a, b) => b.updatedMs - a.updatedMs);
  return buildDocumentSummaries(collected.slice(0, MAX_DOCS_TO_SCAN), startedMs);
}

function buildDocumentSummaries(items, startedMs) {
  const tz = Session.getScriptTimeZone();
  return items.map((item) => {
    const elapsed = Date.now() - startedMs;
    const snippet = elapsed < MAX_SCAN_ELAPSED_MS
      ? extractDocumentSnippet(item.id, item.mimeType)
      : "Preview deferred to stay within Apps Script time limit.";
    return {
      id: item.id,
      title: item.title,
      mimeType: item.mimeType,
      url: item.url,
      folderName: item.folderName,
      lastModifiedIso: Utilities.formatDate(new Date(item.updatedMs), tz, "yyyy-MM-dd"),
      snippet: snippet
    };
  });
}

function collectFolderFiles(folder, folderLabel, skipId, out, depth) {
  const files = folder.getFiles();
  while (files.hasNext() && out.length < 80) {
    const f = files.next();
    if (f.isTrashed() || f.getId() === skipId) continue;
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
        collectFolderFiles(sub, folderLabel + "/" + sub.getName(), skipId, out, depth + 1);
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
