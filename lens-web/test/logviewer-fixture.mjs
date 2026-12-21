export const logEntries = [
    { id: 1, timestamp: '12-06 14:30:45.101', pid: 4120, tid: 4120, level: 'D', tag: 'SampleApp', message: 'Sandbox screen created' },
    { id: 2, timestamp: '12-06 14:30:45.220', pid: 4120, tid: 4133, level: 'I', tag: 'LensServer', message: 'Lens server listening on port 8081' },
    { id: 3, timestamp: '12-06 14:30:46.004', pid: 4120, tid: 4140, level: 'W', tag: 'NetworkClient', message: 'Slow response from /api/profile <1200ms>' },
    { id: 4, timestamp: '12-06 14:30:47.512', pid: 4120, tid: 4140, level: 'E', tag: 'NetworkClient', message: 'Request failed: timeout' }
];

export const logStatus = { state: 'IDLE', totalCaptured: 4, totalDropped: 0, bufferSize: 4, maxBuffer: 3000, minLevel: 'V', newestId: 4 };

export const logSessions = [
    { id: 'session-1', name: 'Checkout crash', createdAt: 1733475600000, createdAtFormatted: '2024-12-06_14-30-00', entryCount: 2 }
];

export const logSessionDetail = {
    ...logSessions[0],
    entries: [
        { id: 10, timestamp: '12-06 14:20:01.000', pid: 4120, tid: 4120, level: 'I', tag: 'Checkout', message: 'Opening checkout' },
        { id: 11, timestamp: '12-06 14:20:02.000', pid: 4120, tid: 4120, level: 'E', tag: 'Checkout', message: 'Payment sheet crashed' }
    ]
};

export function logEntriesAfter(afterId) {
    const entries = logEntries.filter(entry => entry.id > afterId).reverse();
    return { entries, count: entries.length, state: logStatus.state, totalCaptured: logStatus.totalCaptured };
}
