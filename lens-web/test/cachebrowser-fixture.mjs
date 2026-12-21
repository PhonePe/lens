const cacheRoot = '/data/user/0/com.lens.example/cache';

const file = (dir, name, { isDirectory = false, size = 0, mimeType = 'text/plain' } = {}) => ({
    name,
    path: `${dir}/${name}`,
    size,
    lastModified: Date.UTC(2025, 0, 15, 9, 30),
    extension: isDirectory ? '' : name.split('.').pop(),
    isDirectory,
    mimeType: isDirectory ? 'directory' : mimeType,
    readableSize: isDirectory ? '0 B' : `${size} B`,
    lastModifiedFormatted: 'Jan 15, 2025 09:30:00'
});

export const cacheFolders = {
    '': [
        file(cacheRoot, 'session.log', { size: 120 }),
        file(cacheRoot, 'images', { isDirectory: true }),
        file(cacheRoot, 'response.json', { size: 64, mimeType: 'application/json' })
    ],
    [`${cacheRoot}/images`]: [
        file(`${cacheRoot}/images`, 'avatar.png', { size: 2048, mimeType: 'image/png' })
    ]
};

export const cacheStats = {
    totalFiles: 3,
    totalDirectories: 1,
    totalSize: 2232,
    readableTotalSize: '2.2 KB',
    cacheDirectory: cacheRoot
};

export const cacheContents = {
    [`${cacheRoot}/session.log`]: 'first line\nsecond line',
    [`${cacheRoot}/response.json`]: '{"ok":true}'
};

export function cacheResponse(pathname, params) {
    if (pathname === '/api/cache/stats') return cacheStats;
    if (pathname === '/api/cache/list') {
        const path = params.get('path') || '';
        const files = cacheFolders[path];
        if (!files) return { error: 'File not found' };
        return { files, currentPath: path, cacheDirectory: cacheRoot };
    }
    if (pathname === '/api/cache/search') {
        const query = (params.get('query') || '').toLowerCase();
        const files = Object.values(cacheFolders).flat().filter(entry => entry.name.toLowerCase().includes(query));
        return { files, query };
    }
    if (pathname === '/api/cache/view') {
        const path = params.get('path');
        return path in cacheContents ? { content: cacheContents[path], path } : { error: 'File not found' };
    }
    return undefined;
}
