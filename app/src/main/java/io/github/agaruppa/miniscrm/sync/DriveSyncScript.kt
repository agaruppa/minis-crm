package io.github.agaruppa.miniscrm.sync

object DriveSyncScript {

    const val SETUP_GUIDE_RU: String = """
Как настроить общую папку Google Drive (один раз, 2 минуты):
1. Создайте папку в Google Drive и расшарьте её второму пользователю (при желании для просмотра файлов).
2. Скопируйте ID папки из ссылки в браузере:
   https://drive.google.com/drive/folders/<ВОТ_ЭТОТ_ID>
3. Откройте https://script.google.com → Новый проект → вставьте код Code.gs.
4. В начале скрипта впишите свой FOLDER_ID и любой придуманный SYNC_TOKEN.
5. Нажмите «Начать развёртывание» (Deploy) → «Новое развёртывание» → тип «Веб-приложение»:
   • Выполнять от имени: Меня (Me)
   • У кого есть доступ: Все (Anyone)
6. Скопируйте полученный Web App URL и введите URL + SYNC_TOKEN на обоих телефонах в Minis CRM.
"""

    val APPS_SCRIPT_SOURCE: String = """
// Minis CRM — Google Drive Shared Folder Sync Bridge (v1)
// 1. Впишите ID расшаренной папки Google Drive и общий секретный токен:
const FOLDER_ID = 'ВСТАВЬТЕ_ID_ПАПКИ_GOOGLE_DRIVE';
const SYNC_TOKEN = 'ПРИДУМАЙТЕ_СЕКРЕТНЫЙ_ТОКЕН_МИНИМУМ_16_СИМВОЛОВ';

function doGet(e) {
  return jsonResponse({ ok: true, service: 'minis-crm-drive-sync', version: 1 });
}

function doPost(e) {
  try {
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse({ ok: false, error: 'Empty request body' });
    }
    const req = JSON.parse(e.postData.contents);
    if (!req.token || req.token !== SYNC_TOKEN) {
      return jsonResponse({ ok: false, error: 'Unauthorized: invalid sync token' });
    }

    const root = DriveApp.getFolderById(FOLDER_ID);
    const action = String(req.action || '');

    if (action === 'ping') {
      return jsonResponse({
        ok: true,
        folder_name: root.getName(),
        folder_id: root.getId(),
        version: 1,
      });
    }

    const syncDir = getOrCreateSubfolder(root, 'sync');
    const filesDir = getOrCreateSubfolder(root, 'files');

    if (action === 'list') {
      const states = [];
      const it = syncDir.getFiles();
      while (it.hasNext()) {
        const f = it.next();
        const name = f.getName();
        if (name.indexOf('device_') === 0 && name.endsWith('.json')) {
          const devId = name.slice('device_'.length, -'.json'.length);
          states.push({
            file_id: f.getId(),
            name: name,
            device_id: devId,
            updated_at: f.getLastUpdated().toISOString(),
            size: f.getSize(),
          });
        }
      }
      const files = [];
      collectFilesRecursive(filesDir, '', files);
      return jsonResponse({
        ok: true,
        folder_name: root.getName(),
        states: states,
        files: files,
      });
    }

    if (action === 'get_state') {
      const fileId = String(req.file_id || '');
      if (!fileId) return jsonResponse({ ok: false, error: 'Missing file_id' });
      const file = DriveApp.getFileById(fileId);
      if (!isFileInFolder(file, syncDir)) {
        return jsonResponse({ ok: false, error: 'Access denied' });
      }
      return jsonResponse({
        ok: true,
        file_id: file.getId(),
        content: file.getBlob().getDataAsString('UTF-8'),
      });
    }

    if (action === 'put_state') {
      const deviceId = sanitizeId(req.device_id);
      const content = String(req.content || '');
      if (!deviceId || !content) {
        return jsonResponse({ ok: false, error: 'Missing device_id or content' });
      }
      const lock = LockService.getScriptLock();
      lock.waitLock(25000);
      try {
        const fileName = 'device_' + deviceId + '.json';
        const file = upsertTextFile(syncDir, fileName, content, 'application/json');
        upsertTextFile(syncDir, 'latest-merged.json', content, 'application/json');
        return jsonResponse({
          ok: true,
          file_id: file.getId(),
          updated_at: file.getLastUpdated().toISOString(),
        });
      } finally {
        lock.releaseLock();
      }
    }

    if (action === 'upload_file') {
      const relPath = sanitizeRelPath(req.path);
      const mimeType = String(req.mime_type || 'application/octet-stream');
      const b64 = String(req.content_base64 || '');
      if (!relPath || !b64) {
        return jsonResponse({ ok: false, error: 'Missing path or content_base64' });
      }
      const lock = LockService.getScriptLock();
      lock.waitLock(25000);
      try {
        const parts = relPath.split('/');
        const fileName = parts.pop();
        let targetDir = filesDir;
        for (let i = 0; i < parts.length; i++) {
          targetDir = getOrCreateSubfolder(targetDir, parts[i]);
        }
        const bytes = Utilities.base64Decode(b64);
        const blob = Utilities.newBlob(bytes, mimeType, fileName);
        const existing = targetDir.getFilesByName(fileName);
        while (existing.hasNext()) {
          existing.next().setTrashed(true);
        }
        const created = targetDir.createFile(blob);
        return jsonResponse({
          ok: true,
          file_id: created.getId(),
          size: created.getSize(),
        });
      } finally {
        lock.releaseLock();
      }
    }

    if (action === 'download_file') {
      const fileId = String(req.file_id || '');
      if (!fileId) return jsonResponse({ ok: false, error: 'Missing file_id' });
      const file = DriveApp.getFileById(fileId);
      if (!isFileUnderTree(file, filesDir)) {
        return jsonResponse({ ok: false, error: 'Access denied' });
      }
      const blob = file.getBlob();
      return jsonResponse({
        ok: true,
        file_id: file.getId(),
        mime_type: blob.getContentType(),
        size: file.getSize(),
        content_base64: Utilities.base64Encode(blob.getBytes()),
      });
    }

    return jsonResponse({ ok: false, error: 'Unknown action: ' + action });
  } catch (err) {
    return jsonResponse({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

function getOrCreateSubfolder(parent, name) {
  const it = parent.getFoldersByName(name);
  if (it.hasNext()) return it.next();
  return parent.createFolder(name);
}

function upsertTextFile(folder, name, content, mimeType) {
  const it = folder.getFilesByName(name);
  if (it.hasNext()) {
    const f = it.next();
    f.setContent(content);
    return f;
  }
  return folder.createFile(name, content, mimeType);
}

function collectFilesRecursive(folder, prefix, out) {
  const fit = folder.getFiles();
  while (fit.hasNext()) {
    const f = fit.next();
    const name = f.getName();
    if (name === '.nomedia') continue;
    const rel = prefix ? (prefix + '/' + name) : name;
    out.push({
      file_id: f.getId(),
      path: rel,
      size: f.getSize(),
      updated_at: f.getLastUpdated().toISOString(),
    });
  }
  const dit = folder.getFolders();
  while (dit.hasNext()) {
    const sub = dit.next();
    const subPrefix = prefix ? (prefix + '/' + sub.getName()) : sub.getName();
    collectFilesRecursive(sub, subPrefix, out);
  }
}

function isFileInFolder(file, folder) {
  const targetId = folder.getId();
  const parents = file.getParents();
  while (parents.hasNext()) {
    if (parents.next().getId() === targetId) return true;
  }
  return false;
}

function isFileUnderTree(file, rootFolder) {
  const targetId = rootFolder.getId();
  const queue = [];
  const parents = file.getParents();
  while (parents.hasNext()) queue.push(parents.next());
  const visited = {};
  while (queue.length > 0) {
    const cur = queue.shift();
    const id = cur.getId();
    if (id === targetId) return true;
    if (visited[id]) continue;
    visited[id] = true;
    const p = cur.getParents();
    while (p.hasNext()) queue.push(p.next());
  }
  return false;
}

function sanitizeId(raw) {
  return String(raw || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48);
}

function sanitizeRelPath(raw) {
  return String(raw || '')
    .replace(/\\/g, '/')
    .split('/')
    .filter(function(seg) { return seg && seg !== '.' && seg !== '..'; })
    .join('/');
}
""".trimIndent()
}
