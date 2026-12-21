const appRoot = '/data/user/0/com.lens.example';
const deviceRoot = '/storage/emulated/0';
const modified = Date.UTC(2025, 0, 15, 9, 30);

const entry = (dir, name, { size = 0, childCount = 0, isDirectory = false, canWrite = true } = {}) => ({
    name,
    path: `${dir}/${name}`,
    isDirectory,
    size,
    childCount: isDirectory ? childCount : 0,
    lastModified: modified,
    canRead: true,
    canWrite
});

export const fileBrowserPermission = {
    permission: 'READ_EXTERNAL_STORAGE',
    declared: true,
    granted: false,
    mode: 'dialog',
    appInForeground: true,
    manifestSnippet: '<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" />'
};

export const fileBrowserLocations = {
    success: true,
    defaultPath: appRoot,
    locations: [
        { id: 'app', label: 'App data', icon: '📦', path: appRoot, requiresPermission: false, accessible: true },
        { id: 'databases', label: 'Databases', icon: '🗄️', path: `${appRoot}/databases`, requiresPermission: false, accessible: true },
        { id: 'device', label: 'Device storage', icon: '💾', path: deviceRoot, requiresPermission: true, accessible: false }
    ],
    permission: fileBrowserPermission
};

export const fileBrowserFolders = {
    [appRoot]: {
        parentPath: '',
        files: [
            entry(appRoot, 'databases', { isDirectory: true, childCount: 2 }),
            entry(appRoot, 'shared_prefs', { isDirectory: true, childCount: 1 }),
            entry(appRoot, 'empty', { isDirectory: true, childCount: 0 }),
            entry(appRoot, 'notes.txt', { size: 1234 }),
            entry(appRoot, 'config.json', { size: 2048, canWrite: false })
        ]
    },
    [`${appRoot}/databases`]: {
        parentPath: appRoot,
        files: [
            entry(`${appRoot}/databases`, 'app.db', { size: 3 * 1024 * 1024 }),
            entry(`${appRoot}/databases`, 'app.db-wal', { size: 512 })
        ]
    },
    [`${appRoot}/shared_prefs`]: {
        parentPath: appRoot,
        files: [entry(`${appRoot}/shared_prefs`, 'settings.xml', { size: 640 })]
    },
    [`${appRoot}/empty`]: { parentPath: appRoot, files: [] }
};

export const fileBrowserStorage = {
    success: true,
    totalSpace: 64 * 1024 ** 3,
    usedSpace: 16 * 1024 ** 3,
    availableSpace: 48 * 1024 ** 3
};

export function fileBrowserResponse(pathname, params) {
    if (pathname === '/api/files/locations') return fileBrowserLocations;
    if (pathname === '/api/files/permission-status') return { ...fileBrowserPermission, success: true };
    if (pathname === '/api/files/storage-info') return fileBrowserStorage;
    if (pathname !== '/api/files/list') return undefined;
    const path = params.get('path') || appRoot;
    if (path === deviceRoot || path.startsWith(`${deviceRoot}/`)) {
        return {
            success: false,
            code: 'permission_required',
            path,
            error: 'Storage permission is required to browse device storage',
            permission: fileBrowserPermission
        };
    }
    const folder = fileBrowserFolders[path];
    if (!folder) return { success: false, code: 'not_found', error: `Folder does not exist: ${path}` };
    return { success: true, currentPath: path, parentPath: folder.parentPath, canWrite: true, files: folder.files };
}
