const start = Date.UTC(2024, 11, 6, 14, 30, 0);

const details = [
    {
        id: 3, sessionId: 's1', startTimeMs: start + 3000, endTimeMs: start + 3420, durationMs: 420, protocol: 'HTTP',
        method: 'POST', host: 'api.example.test', port: 80, path: '/v1/orders', queryString: 'source=lens',
        fullUrl: 'http://api.example.test/v1/orders?source=lens', requestSizeBytes: 512, responseCode: 201,
        responseMessage: 'Created', responseSizeBytes: 2048, totalBytes: 2560, sourceHint: 'OkHttp', isComplete: true,
        requestHeaders: { 'Content-Type': 'application/json', Authorization: '[REDACTED]' },
        requestBody: '{"item":"coffee","qty":2}',
        responseHeaders: { 'Content-Type': 'application/json' },
        responseBody: '{"orderId":"A-17","status":"created"}'
    },
    {
        id: 2, sessionId: 's1', startTimeMs: start + 2000, endTimeMs: start + 5400, durationMs: 3400, protocol: 'HTTPS',
        method: null, host: 'cdn.example.test', port: 443, path: null, queryString: null, fullUrl: 'cdn.example.test',
        requestSizeBytes: 900, responseCode: 0, responseMessage: null, responseSizeBytes: 1572864, totalBytes: 1573764,
        sourceHint: null, isComplete: false, requestHeaders: {}, requestBody: null, responseHeaders: {}, responseBody: null
    },
    {
        id: 1, sessionId: 's1', startTimeMs: start + 1000, endTimeMs: start + 1012, durationMs: 12, protocol: 'DNS',
        method: null, host: 'api.example.test', port: 53, path: null, queryString: null, fullUrl: 'api.example.test',
        requestSizeBytes: 40, responseCode: 0, responseMessage: null, responseSizeBytes: 56, totalBytes: 96,
        sourceHint: null, isComplete: true, requestHeaders: {}, requestBody: null, responseHeaders: {}, responseBody: null
    }
];

export const vpnTrafficDetails = Object.fromEntries(details.map(entry => [entry.id, entry]));

export const vpnTrafficEntries = {
    entries: details.map(({ requestHeaders, requestBody, responseHeaders, responseBody, ...entry }) => entry),
    count: details.length,
    total: details.length,
    sessions: { s1: start },
    currentSessionId: 's1'
};

export const vpnTrafficStatus = {
    captureState: 'IDLE', isRecording: false, isVpnActive: false, capturedEntries: details.length,
    totalCaptured: details.length, currentSessionId: 's1', appPackage: 'com.example.sandbox', appName: 'Sandbox'
};
