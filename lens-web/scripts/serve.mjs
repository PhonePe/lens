import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { resolve, extname, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { report, features } from '../test/fixture.mjs';
import { stateTree, expandedState, stateHistory, stateCode } from '../test/statewatcher-fixture.mjs';
import { layoutSnapshot, layoutCapture } from '../test/layoutinspector-fixture.mjs';
import { preferences, preferenceChanges } from '../test/sharedpreferences-fixture.mjs';
import { dataStoreList, dataStoreChanges } from '../test/datastore-fixture.mjs';
import { resourceStrings, resourceColors, resourceDimens, resourceExport } from '../test/resources-fixture.mjs';
import { exportList } from '../test/export-fixture.mjs';
import { vpnTrafficStatus, vpnTrafficEntries, vpnTrafficDetails } from '../test/vpntraffic-fixture.mjs';
import { imageCacheStats, imageCachePage, imageCacheMetadata, imageCacheEnvelope, imagePreviewSvg } from '../test/imagecache-fixture.mjs';
import { screenMirrorMetadata, screenMirrorPng } from '../test/screenmirror-fixture.mjs';
import { databaseResponse } from '../test/database-fixture.mjs';
import { interceptorResponse } from '../test/networkinterceptor-fixture.mjs';
import { fileBrowserResponse } from '../test/filebrowser-fixture.mjs';
import { crashLogs } from '../test/crash-fixture.mjs';
import { cacheResponse } from '../test/cachebrowser-fixture.mjs';
import { stressLabState } from '../test/stresslab-fixture.mjs';
import { logStatus, logSessions, logSessionDetail, logEntriesAfter } from '../test/logviewer-fixture.mjs';

const root = resolve(fileURLToPath(new URL('../build/bundle/', import.meta.url)));
const types = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript' };
const server = createServer(async (req, res) => {
    const url = new URL(req.url, 'http://localhost');
    res.setHeader('Cache-Control', 'no-store');
    const pages = {
        '/': 'appinfo', '/section/appinfo': 'appinfo',
        '/section/statewatcher': 'statewatcher', '/section/layoutinspector': 'layoutinspector',
        '/section/sharedpreferences': 'sharedpreferences', '/section/datastore': 'datastore',
        '/section/resources': 'resources', '/section/export': 'export',
        '/section/logviewer': 'logviewer', '/section/stresslab': 'stresslab',
        '/section/vpntraffic': 'vpntraffic', '/section/imagecache': 'imagecache',
        '/section/jsontools': 'jsontools', '/section/screenmirror': 'screenmirror',
        '/section/database': 'database', '/section/networkinterceptor': 'networkinterceptor',
        '/section/filebrowser': 'filebrowser', '/section/crash': 'crash',
        '/section/cachebrowser': 'cachebrowser'
    };
    if (pages[url.pathname]) {
        res.writeHead(302, { Location: `/web/${pages[url.pathname]}/index.html${url.search}` }).end();
        return;
    }
    if (req.method !== 'GET' && req.method !== 'HEAD') {
        res.writeHead(405, { 'Content-Type': 'application/json' }).end(JSON.stringify({ success: false, error: 'The standalone preview is read-only' }));
        return;
    }
    if (url.pathname === '/api/screen/capture') {
        res.writeHead(200, { 'Content-Type': 'image/png' }).end(screenMirrorPng);
        return;
    }
    if (url.pathname === '/api/imagecache/image') {
        res.writeHead(200, { 'Content-Type': 'image/svg+xml' }).end(imagePreviewSvg);
        return;
    }
    const imagePaging = { page: Number(url.searchParams.get('page') || 0), pageSize: Number(url.searchParams.get('pageSize') || 50) };
    if (url.pathname.startsWith('/api/imagecache/library/')) {
        const library = decodeURIComponent(url.pathname.split('/').pop());
        res.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(imageCacheEnvelope(imageCachePage({ ...imagePaging, library }))));
        return;
    }
    if (url.pathname === '/api/layoutinspector/capture') {
        res.writeHead(200, { 'Content-Type': 'image/svg+xml' }).end(layoutCapture);
        return;
    }
    const data = databaseResponse(url.pathname, url.searchParams) || interceptorResponse(url.pathname, url.searchParams) ||
        fileBrowserResponse(url.pathname, url.searchParams) || cacheResponse(url.pathname, url.searchParams) || {
        '/api/lens/features': features,
        '/api/appinfo/full': report,
        '/api/appinfo/memory': report.memory,
        '/api/statewatcher/tree': stateTree,
        '/api/statewatcher/expand': expandedState,
        '/api/statewatcher/history': stateHistory,
        '/api/statewatcher/code': stateCode,
        '/api/statewatcher/export': {
            exportedAt: 1700000000000,
            exportedAtFormatted: '2023-11-14 22:13:20',
            state: stateTree,
            recentStateChanges: stateHistory.history
        },
        '/api/layoutinspector/snapshot': layoutSnapshot,
        '/api/sharedprefs/all': preferences,
        '/api/sharedprefs/files': [...new Set(preferences.map(preference => preference.fileName))],
        '/api/sharedprefs/recent-changes': preferenceChanges,
        '/api/sharedprefs/key-exists': { exists: preferences.some(preference =>
            preference.fileName === url.searchParams.get('fileName') && preference.key === url.searchParams.get('key')) },
        '/api/datastore/list': dataStoreList,
        '/api/datastore/recent-changes': dataStoreChanges,
        '/api/resources/strings': resourceStrings,
        '/api/resources/colors': resourceColors,
        '/api/resources/dimens': resourceDimens,
        '/api/resources/export': resourceExport,
        '/api/export/list': exportList,
        '/api/logs/status': logStatus,
        '/api/logs/entries': logEntriesAfter(Number(url.searchParams.get('afterId') || 0)),
        '/api/logs/sessions': { sessions: logSessions, count: logSessions.length },
        [`/api/logs/sessions/${logSessionDetail.id}`]: logSessionDetail,
        '/api/stresslab/state': stressLabState,
        '/api/crash/list': crashLogs,
        '/api/crash/count': { count: crashLogs.length },
        '/api/vpntraffic/status': vpnTrafficStatus,
        '/api/vpntraffic/entries': vpnTrafficEntries,
        '/api/screen/metadata': screenMirrorMetadata,
        '/api/imagecache/stats': imageCacheEnvelope(imageCacheStats),
        '/api/imagecache/list': imageCacheEnvelope(imageCachePage(imagePaging)),
        '/api/imagecache/search': imageCacheEnvelope(imageCachePage({ ...imagePaging, query: url.searchParams.get('query') })),
        '/api/imagecache/metadata': imageCacheEnvelope(imageCacheMetadata(url.searchParams.get('path'))),
        ...Object.fromEntries(Object.entries(vpnTrafficDetails).map(([id, entry]) => [`/api/vpntraffic/entry/${id}`, entry]))
    }[url.pathname];
    if (data) {
        res.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(data));
        return;
    }
    try {
        const path = resolve(root, '.' + decodeURIComponent(url.pathname.replace(/^\/(?:assets|web)/, '')));
        if (!path.startsWith(root + sep)) {
            res.writeHead(404).end('Not found');
            return;
        }
        const body = await readFile(path);
        res.writeHead(200, { 'Content-Type': types[extname(path)] || 'application/octet-stream' }).end(body);
    } catch (error) {
        if (error.code !== 'ENOENT' && error.code !== 'EISDIR') console.error(error);
        res.writeHead(error.code === 'ENOENT' || error.code === 'EISDIR' ? 404 : 500).end('Unable to serve resource');
    }
});
server.listen(Number(process.env.PORT || 4173), '127.0.0.1', () => {
    console.log('Lens web preview: http://127.0.0.1:' + server.address().port);
});
