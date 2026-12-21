const created = Date.UTC(2024, 11, 6, 14, 30, 0);

export const interceptorRules = [
    {
        id: 'rule-login-0001', name: 'Mock Login Success', enabled: true, method: 'POST',
        urlPattern: '/api/login', isRegex: false, responseCode: 200, responseMessage: 'OK',
        responseHeaders: { 'Content-Type': 'application/json' }, responseBody: '{"success": true, "token": "demo"}',
        delayMs: 0, createdAt: created, updatedAt: created
    },
    {
        id: 'rule-users-0002', name: 'Users Server Error', enabled: false, method: 'GET',
        urlPattern: '.*/api/users/[0-9]+', isRegex: true, responseCode: 500, responseMessage: 'Internal Server Error',
        responseHeaders: {}, responseBody: '{"error": "Server error"}', delayMs: 0, createdAt: created, updatedAt: created
    },
    {
        id: 'rule-slow-0003', name: 'Slow Catalog', enabled: true, method: 'ANY',
        urlPattern: '/catalog', isRegex: false, responseCode: 404, responseMessage: 'Not Found',
        responseHeaders: {}, responseBody: '', delayMs: 1500, createdAt: created, updatedAt: created
    }
];

export const interceptorStatus = {
    mockModeEnabled: false,
    totalRules: interceptorRules.length,
    activeRules: interceptorRules.filter(rule => rule.enabled).length
};

const hit = (id, method, url, rule, responseCode, responseMessage, time, durationMs, extra = {}) => {
    const parsed = new URL(url);
    return {
        id, timestamp: created, formattedTime: time, formattedDate: `2024-12-06 ${time.slice(0, 8)}`,
        method, url, host: parsed.host, path: parsed.pathname, ruleId: rule.id, ruleName: rule.name,
        responseCode, responseMessage, delayMs: rule.delayMs, durationMs, ...extra
    };
};

export const interceptorHistory = [
    hit('hit-1', 'POST', 'https://api.example.com/api/login', interceptorRules[0], 200, 'OK', '14:30:05.120', 12),
    hit('hit-2', 'GET', 'https://shop.example.com/catalog', interceptorRules[2], 404, 'Not Found', '14:29:41.007', 1508)
];

export const interceptorHistoryDetails = {
    'hit-1': {
        ...interceptorHistory[0],
        requestHeaders: { 'Content-Type': 'application/json', 'X-Request-Id': 'demo-1' },
        requestBody: '{"user": "demo"}',
        responseHeaders: { 'Content-Type': 'application/json' },
        responseBody: interceptorRules[0].responseBody
    },
    'hit-2': {
        ...interceptorHistory[1],
        requestHeaders: {}, requestBody: '', responseHeaders: {}, responseBody: ''
    }
};

export const interceptorHistoryStats = {
    totalCount: interceptorHistory.length,
    methodCounts: { POST: 1, GET: 1 },
    ruleHitCounts: { [interceptorRules[0].id]: 1, [interceptorRules[2].id]: 1 },
    recordingEnabled: true
};

export function interceptorResponse(pathname, params) {
    if (pathname === '/api/interceptor/rules') return interceptorRules;
    if (pathname === '/api/interceptor/status') return interceptorStatus;
    if (pathname === '/api/interceptor/history/stats') return interceptorHistoryStats;
    if (pathname === '/api/interceptor/history') {
        const method = params.get('method');
        const search = (params.get('search') || '').toLowerCase();
        return interceptorHistory.filter(entry => (!method || entry.method === method) &&
            (!search || entry.url.toLowerCase().includes(search) || entry.ruleName.toLowerCase().includes(search)));
    }
    const detail = pathname.match(/^\/api\/interceptor\/history\/([^/]+)$/);
    if (detail) return interceptorHistoryDetails[decodeURIComponent(detail[1])] || { error: 'Not found' };
    return undefined;
}
