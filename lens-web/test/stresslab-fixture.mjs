const now = Date.UTC(2024, 11, 6, 14, 30, 0);

export const stressLabState = {
    process: { pid: 4120, startedAt: now - 125000, uptimeMs: 125000, heapUsedBytes: 18874368, heapMaxBytes: 268435456 },
    activityCount: 2,
    tasks: [{
        taskId: 42,
        activities: [
            {
                id: 2, name: 'DetailsActivity', fullName: 'com.example.sandbox.DetailsActivity', state: 'RESUMED',
                isTop: true, isTaskRoot: false, restored: true, createdAt: now - 20000,
                savedState: {
                    bytes: 153600, keyCount: 2, at: now - 30000,
                    entries: [
                        { key: 'android:viewHierarchyState', bytes: 4096, children: [] },
                        { key: 'androidx.lifecycle.BundlableSavedStateRegistry.key', bytes: 149504, children: [
                            { key: 'androidx.compose.runtime.saveable.SaveableStateRegistry:details', bytes: 148000 }
                        ] }
                    ]
                }
            },
            {
                id: 1, name: 'MainActivity', fullName: 'com.example.sandbox.MainActivity', state: 'STOPPED',
                isTop: false, isTaskRoot: true, restored: false, createdAt: now - 120000
            }
        ]
    }],
    processDeath: {
        verdict: 'restored', pid: 4120, previousPid: 3988, killedAt: now - 60000, reopenedAt: now - 20000,
        resumed: 'com.example.sandbox.DetailsActivity', expectedTop: 'com.example.sandbox.DetailsActivity',
        previousStack: ['MainActivity', 'DetailsActivity'], restoredActivities: 2
    },
    timeline: [
        { at: now - 20000, source: 'DetailsActivity', event: 'onCreate', detail: 'restored', kind: 'lifecycle' },
        { at: now - 10000, source: 'Lens', event: 'onTrimMemory(running_low = 10)', detail: 'heap 18.0 MB → 17.5 MB', kind: 'lens' }
    ]
};
