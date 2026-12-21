export const report = {
    app: {
        packageName: 'example.lens', appName: 'Lens Example', versionName: '1.0', versionCode: 1,
        targetSdk: 35, minSdk: 23, compileSdk: 35, isDebuggable: true, processName: 'example.lens',
        apkSize: '10 MB', installTime: 1700000000000, lastUpdateTime: 1700000000000,
        dataDir: '/data/example', sourceDir: '/app/example.apk', nativeLibraryDir: '/app/lib'
    },
    device: {
        manufacturer: 'Example', model: 'Test device', brand: 'Example', device: 'test',
        androidVersion: '15', apiLevel: 35, buildType: 'debug', hardware: 'test',
        screenWidthPx: 1080, screenHeightPx: 1920, density: 3, densityDpi: 480,
        densityBucket: 'xxhdpi', cpuCores: 4, supportedAbis: ['arm64-v8a']
    },
    memory: {
        heapUsagePercent: 25, heapUsed: '25 MB', heapMax: '100 MB', heapFree: '75 MB',
        nativeHeapAllocated: '5 MB', nativeHeapSize: '10 MB', totalRam: '8 GB',
        availableRam: '4 GB', lowMemory: false, totalStorage: '128 GB', freeStorage: '64 GB'
    },
    permissions: { total: 2, permissions: [
        { name: 'android.permission.INTERNET', shortName: 'INTERNET', granted: true, isDangerous: false },
        { name: 'android.permission.CAMERA', shortName: 'CAMERA', granted: false, isDangerous: true }
    ] },
    components: { activityCount: 1, activities: [{ name: 'MainActivity', exported: true }], services: [], receivers: [], providers: [] },
    libraries: { count: 2, libraries: [
        { groupId: 'androidx.core', artifactId: 'core', coordinate: 'androidx.core:core:1.0', version: '1.0', category: 'AndroidX' },
        { groupId: 'io.ktor', artifactId: 'server', coordinate: 'io.ktor:server:3.1', version: '3.1', category: 'Networking' }
    ] }
};

export const features = {
    version: 1,
    features: [
        { id: 'appinfo', displayName: 'App Info', icon: '', category: 'BUILT_IN', href: '/section/appinfo' },
        { id: 'statewatcher', displayName: 'State Watcher', icon: '🧠', category: 'BUILT_IN', href: '/section/statewatcher' },
        { id: 'layoutinspector', displayName: 'Layout Inspector', icon: '🔍', category: 'BUILT_IN', href: '/section/layoutinspector' },
        { id: 'sharedpreferences', displayName: 'SharedPreferences', icon: '📁', category: 'BUILT_IN', href: '/section/sharedpreferences' },
        { id: 'datastore', displayName: 'DataStore', icon: '🗃️', category: 'BUILT_IN', href: '/section/datastore' },
        { id: 'resources', displayName: 'Resources', icon: '🎨', category: 'BUILT_IN', href: '/section/resources' },
        { id: 'export', displayName: 'Export Info', icon: '📤', category: 'BUILT_IN', href: '/section/export' },
        { id: 'logviewer', displayName: 'Log Viewer', icon: '📋', category: 'BUILT_IN', href: '/section/logviewer' },
        { id: 'stresslab', displayName: 'Stress Lab', icon: '🧪', category: 'BUILT_IN', href: '/section/stresslab' },
        { id: 'vpntraffic', displayName: 'Network Traffic', icon: '🌐', category: 'BUILT_IN', href: '/section/vpntraffic' },
        { id: 'imagecache', displayName: 'Cached Images', icon: '🖼️', category: 'BUILT_IN', href: '/section/imagecache' },
        { id: 'jsontools', displayName: 'JSON Tools', icon: '🛠️', category: 'BUILT_IN', href: '/section/jsontools' },
        { id: 'screenmirror', displayName: 'Screen Mirror', icon: '📱', category: 'BUILT_IN', href: '/section/screenmirror' },
        { id: 'database', displayName: 'Database', icon: '🗄️', category: 'BUILT_IN', href: '/section/database' },
        { id: 'networkinterceptor', displayName: 'Network Interceptor', icon: '🔀', category: 'BUILT_IN', href: '/section/networkinterceptor' },
        { id: 'filebrowser', displayName: 'File Browser', icon: '📂', category: 'BUILT_IN', href: '/section/filebrowser' },
        { id: 'crash', displayName: 'Crash Logs', icon: '💥', category: 'BUILT_IN', href: '/section/crash' },
        { id: 'cachebrowser', displayName: 'Cache Browser', icon: '🗂️', category: 'BUILT_IN', href: '/section/cachebrowser' },
        { id: 'example', displayName: 'Example Feature', icon: '', category: 'CUSTOM', href: '/section/example' }
    ]
};
