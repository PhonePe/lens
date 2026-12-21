import { test, expect } from '@playwright/test';
import { interceptorResponse, interceptorRules } from './networkinterceptor-fixture.mjs';

async function mockInterceptor(page, { rules = interceptorRules } = {}) {
    const calls = [];
    let mockModeEnabled = false;
    let recordingEnabled = true;
    await page.route('**/api/interceptor/**', async route => {
        const request = route.request();
        const url = new URL(request.url());
        const body = request.postData();
        if (request.method() === 'GET') {
            if (url.pathname === '/api/interceptor/rules') return route.fulfill({ json: rules });
            if (url.pathname === '/api/interceptor/status') return route.fulfill({ json: { mockModeEnabled } });
            const json = interceptorResponse(url.pathname, url.searchParams);
            if (url.pathname === '/api/interceptor/history/stats') return route.fulfill({ json: { ...json, recordingEnabled } });
            return route.fulfill({ json });
        }
        calls.push({ method: request.method(), path: url.pathname, body });
        if (url.pathname === '/api/interceptor/toggle') {
            mockModeEnabled = !mockModeEnabled;
            return route.fulfill({ json: { success: true, mockModeEnabled } });
        }
        if (url.pathname === '/api/interceptor/history/recording') {
            recordingEnabled = !recordingEnabled;
            return route.fulfill({ json: { success: true, recordingEnabled } });
        }
        if (url.pathname === '/api/interceptor/rules/import') {
            return route.fulfill({ json: { success: true, count: JSON.parse(body).length } });
        }
        return route.fulfill({ json: { success: true } });
    });
    return calls;
}

const multipart = (body, name) => body.match(new RegExp(`name="${name}"\\r\\n\\r\\n([^\\r]*)`))?.[1];

test('Network Interceptor bundle loads its layout and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto('/section/networkinterceptor');
    await expect(page).toHaveURL(/\/web\/networkinterceptor\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Network Interceptor');
    await expect(page.locator('#mockModeStatusText')).toHaveText(/ENABLED|DISABLED/);
    await expect(page.locator('#rulesContainer')).not.toContainText('Loading mock rules...');
    await expect(page.locator('#panelRules')).toBeVisible();
    await expect(page.locator('#panelHistory')).toBeHidden();
    await expect(page.locator('#ruleEditorModal')).toBeHidden();
    await expect(page.locator('#historyDetailOverlay')).toBeHidden();
    await expect(page.locator('#importFileInput')).toBeHidden();
    for (const asset of ['css/layout.css', 'css/tabs.css', 'css/filters.css', 'css/rules.css', 'css/modal.css', 'js/networkinterceptor.js']) {
        expect((await request.get(`/web/networkinterceptor/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Network Interceptor filters, edits, toggles and manages mock rules', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const calls = await mockInterceptor(page);
    await page.goto('/section/networkinterceptor');
    await expect(page.locator('.ni-rule-card')).toHaveCount(3);
    await expect(page.locator('#totalRules')).toHaveText('3');
    await expect(page.locator('#activeRules')).toHaveText('2');
    await expect(page.locator('#activeRules')).toHaveCSS('color', 'rgb(76, 175, 80)');
    await expect(page.locator('#inactiveRules')).toHaveText('1');
    await expect(page.locator('#regexRules')).toHaveText('1');
    const slow = page.locator('.ni-rule-card', { hasText: 'Slow Catalog' });
    await expect(slow.locator('.ni-badge.delay')).toHaveText('⏱️ 1500ms');
    await expect(page.locator('.ni-rule-card.disabled')).toContainText('Users Server Error');

    await page.locator('.ni-filter-chip[data-filter="inactive"]').click();
    await expect(page.locator('.ni-rule-card')).toHaveCount(1);
    await page.locator('.ni-filter-chip[data-filter="regex"]').click();
    await expect(page.locator('.ni-rule-card')).toContainText(['Users Server Error']);
    await page.locator('.ni-filter-chip[data-filter="all"]').click();
    await page.locator('#ruleSearch').fill('login');
    await expect(page.locator('.ni-rule-card')).toHaveCount(1);
    await expect(page.locator('#showingCount')).toHaveText('1');
    await page.locator('#clearSearchBtn').click();
    await expect(page.locator('.ni-rule-card')).toHaveCount(3);

    await page.locator('#toggleMockModeBtn').click();
    await expect(page.locator('#mockModeStatusText')).toHaveText('ENABLED');
    await expect(page.locator('#toggleMockModeBtn')).toHaveText('Disable Mock Mode');
    await expect(page.locator('.ni-toast')).toHaveText('✓ Mock Mode ENABLED');

    await page.locator('#createRuleBtn').click();
    await expect(page.locator('#ruleEditorModal')).toBeVisible();
    await expect(page.locator('#modalTitle')).toHaveText('✨ Create Mock Rule');
    await page.locator('#ruleName').fill('Profile Unauthorized');
    await page.locator('#ruleMethod').selectOption('GET');
    await page.locator('#ruleUrlPattern').fill('/api/profile');
    await page.locator('.ni-preset-btn[data-preset="unauthorized"]').click();
    await expect(page.locator('#ruleResponseCode')).toHaveValue('401');
    await expect(page.locator('#ruleResponseMessage')).toHaveValue('Unauthorized');
    await page.locator('#saveRuleBtn').click();
    await expect(page.locator('#ruleEditorModal')).toBeHidden();
    await expect(page.locator('.ni-toast')).toHaveText('Rule created!');
    const created = calls.find(call => call.path === '/api/interceptor/rule');
    expect(created.method).toBe('POST');
    expect(multipart(created.body, 'name')).toBe('Profile Unauthorized');
    expect(multipart(created.body, 'method')).toBe('GET');
    expect(multipart(created.body, 'responseCode')).toBe('401');

    await page.locator('.ni-rule-card', { hasText: 'Mock Login Success' }).getByRole('button', { name: '✏️ Edit' }).click();
    await expect(page.locator('#modalTitle')).toHaveText('✏️ Edit Mock Rule');
    await expect(page.locator('#ruleUrlPattern')).toHaveValue('/api/login');
    await page.locator('#clearResponseBodyBtn').click();
    await expect(page.locator('#ruleResponseBody')).toHaveValue('');
    await page.locator('#ruleDelayMs').fill('250');
    await page.locator('#saveRuleBtn').click();
    await expect(page.locator('.ni-toast')).toHaveText('Rule updated!');
    const updated = calls.find(call => call.path === '/api/interceptor/rule/rule-login-0001');
    expect(updated.method).toBe('PUT');
    expect(multipart(updated.body, 'delayMs')).toBe('250');

    await page.locator('.ni-rule-card', { hasText: 'Slow Catalog' }).locator('.ni-toggle').click();
    await expect(page.locator('.ni-toast')).toHaveText('Rule disabled!');
    const toggled = calls.find(call => call.path === '/api/interceptor/rule/rule-slow-0003/toggle');
    expect(multipart(toggled.body, 'enabled')).toBe('false');

    page.once('dialog', dialog => dialog.accept());
    await page.locator('.ni-rule-card', { hasText: 'Users Server Error' }).locator('.ni-action-btn.danger').click();
    await expect(page.locator('.ni-toast')).toHaveText('Rule deleted!');
    expect(calls).toContainEqual(expect.objectContaining({ method: 'DELETE', path: '/api/interceptor/rule/rule-users-0002' }));

    const download = page.waitForEvent('download');
    await page.locator('#exportRulesBtn').click();
    const exported = await download;
    expect(exported.suggestedFilename()).toMatch(/^mock_rules_\d+\.json$/);
    await expect(page.locator('.ni-toast')).toHaveText('Exported 3 rules');

    const chooser = page.waitForEvent('filechooser');
    await page.locator('#importRulesBtn').click();
    await (await chooser).setFiles({ name: 'rules.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(interceptorRules.slice(0, 2))) });
    await expect(page.locator('.ni-toast')).toHaveText('✓ Imported 2 rules successfully!');
    await page.locator('#importFileInput').setInputFiles({ name: 'bad.json', mimeType: 'application/json', buffer: Buffer.from('{"rules": []}') });
    await expect(page.locator('.ni-toast.error')).toHaveText('Invalid file: expected a JSON array of rules');

    page.once('dialog', dialog => dialog.accept());
    await page.locator('#clearAllRulesBtn').click();
    await expect(page.locator('.ni-toast')).toHaveText('All rules cleared!');
    expect(calls).toContainEqual(expect.objectContaining({ path: '/api/interceptor/rules/clear' }));
    expect(errors).toEqual([]);
});

test('Network Interceptor safely binds rule actions and reports non-JSON API failures', async ({ page }) => {
    const id = "rule-');window.networkInjected=true;//";
    await page.addInitScript(() => { window.networkInjected = false; });
    await mockInterceptor(page, { rules: [{ ...interceptorRules[0], id }] });
    await page.goto('/section/networkinterceptor');
    const card = page.locator('.ni-rule-card');
    await expect(card.locator('[data-rule-action="edit"]')).toHaveAttribute('data-rule-id', id);
    await expect(card.locator('[data-rule-action="edit"]')).not.toHaveAttribute('onclick', /.+/);
    await card.locator('[data-rule-action="edit"]').click();
    await expect(page.locator('#ruleEditorModal')).toHaveClass(/open/);
    expect(await page.evaluate(() => window.networkInjected)).toBe(false);
    await page.locator('#closeModalBtn').click();

    await page.route('**/api/interceptor/rules', route => route.fulfill({ status: 502, body: 'not JSON' }));
    await page.locator('#refreshRulesBtn').click();
    await expect(page.locator('#rulesContainer')).toContainText('Request failed (502)');
});

test('Network Interceptor shows hit history, details and recording state', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const calls = await mockInterceptor(page);
    await page.goto('/section/networkinterceptor');
    await page.locator('#tabHistory').click();
    await expect(page.locator('#panelHistory')).toBeVisible();
    await expect(page.locator('#panelRules')).toBeHidden();
    await expect(page.locator('#historyTableBody tr')).toHaveCount(2);
    await expect(page.locator('#historyTotalCount')).toHaveText('2');
    await expect(page.locator('#tabHistoryBadge')).toHaveText('2');
    await expect(page.locator('#historyGetCount')).toHaveText('1');
    await expect(page.locator('#historyPostCount')).toHaveText('1');
    await expect(page.locator('#historyOtherCount')).toHaveText('0');
    await expect(page.locator('#historyTableBody .code-cell.code-4xx')).toHaveText('404');

    await page.locator('#historyMethodFilter').selectOption('POST');
    await expect(page.locator('#historyTableBody tr')).toHaveCount(1);
    await expect(page.locator('#historyTableBody')).toContainText('/api/login');
    await page.locator('#historyMethodFilter').selectOption('');
    await page.locator('#historySearch').fill('catalog');
    await expect(page.locator('#historyTableBody tr')).toHaveCount(1);
    await expect(page.locator('#historyTableBody')).toContainText('Slow Catalog');
    await page.locator('#historySearch').fill('nothing-matches');
    await expect(page.locator('#historyTableBody')).toContainText('No interception history yet');
    await page.locator('#historySearch').fill('');
    await expect(page.locator('#historyTableBody tr')).toHaveCount(2);

    await page.locator('#historyTableBody tr', { hasText: '/api/login' }).click();
    await expect(page.locator('#historyDetailOverlay')).toBeVisible();
    await expect(page.locator('#historyDetailTitle')).toHaveText('Hit: POST /api/login');
    await expect(page.locator('#historyDetailBody')).toContainText('X-Request-Id: demo-1');
    await expect(page.locator('#historyDetailBody')).toContainText('{"user": "demo"}');
    await page.locator('#closeHistoryDetailBtn').click();
    await expect(page.locator('#historyDetailOverlay')).toBeHidden();

    await expect(page.locator('#toggleRecordingBtn')).toHaveText('⏺️ Recording');
    await page.locator('#toggleRecordingBtn').click();
    await expect(page.locator('#toggleRecordingBtn')).toHaveText('⏸️ Paused');
    await expect(page.locator('.ni-toast')).toHaveText('Recording paused');

    page.once('dialog', dialog => dialog.accept());
    await page.locator('#clearHistoryBtn').click();
    await expect(page.locator('.ni-toast')).toHaveText('History cleared!');
    expect(calls.map(call => call.path)).toEqual(['/api/interceptor/history/recording', '/api/interceptor/history/clear']);
    expect(errors).toEqual([]);
});

test('Network Interceptor opens a prefilled rule from a deep link', async ({ page }) => {
    await mockInterceptor(page, { rules: [] });
    await page.goto('/section/networkinterceptor?createRule=true&method=POST&urlPattern=%2Fapi%2Fcheckout&responseCode=503&responseBody=%7B%22down%22%3Atrue%7D');
    await expect(page.locator('#rulesContainer')).toContainText('No mock rules found');
    await expect(page.locator('#ruleEditorModal')).toBeVisible();
    await expect(page.locator('#ruleName')).toHaveValue('/api/checkout');
    await expect(page.locator('#ruleMethod')).toHaveValue('POST');
    await expect(page.locator('#ruleUrlPattern')).toHaveValue('/api/checkout');
    await expect(page.locator('#ruleResponseCode')).toHaveValue('503');
    await expect(page.locator('#ruleResponseMessage')).toHaveValue('Error');
    await expect(page.locator('#ruleResponseBody')).toHaveValue('{"down":true}');
    await expect(page).toHaveURL(/\/web\/networkinterceptor\/index\.html$/);
    await page.locator('#ruleEditorModal').click({ position: { x: 5, y: 5 } });
    await expect(page.locator('#ruleEditorModal')).toBeHidden();
});

test.describe('Android Network Interceptor', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('creates and deletes a disabled rule without changing mock mode', async ({ page, request }) => {
        const status = await (await request.get('/api/interceptor/status')).json();
        const name = `Lens E2E ${Date.now()}`;
        const findRule = async () => (await (await request.get('/api/interceptor/rules')).json()).find(rule => rule.name === name);
        try {
            await page.goto('/section/networkinterceptor');
            await expect(page.locator('#mockModeStatusText')).toHaveText(status.mockModeEnabled ? 'ENABLED' : 'DISABLED');
            await expect(page.locator('#totalRules')).toHaveText(String(status.totalRules));

            await page.locator('#createRuleBtn').click();
            await page.locator('#ruleName').fill(name);
            await page.locator('#ruleMethod').selectOption('GET');
            await page.locator('#ruleUrlPattern').fill('/lens-e2e-never-called');
            await page.locator('.ni-preset-btn[data-preset="notfound"]').click();
            await page.locator('#saveRuleBtn').click();
            const card = page.locator('.ni-rule-card', { hasText: name });
            await expect(card).toBeVisible();
            await expect(card.locator('.ni-badge.status-4xx')).toHaveText('404');

            await card.locator('.ni-toggle').click();
            await expect(card).toHaveClass(/disabled/);
            expect((await findRule()).enabled).toBe(false);

            page.once('dialog', dialog => dialog.accept());
            await card.locator('.ni-action-btn.danger').click();
            await expect(card).toHaveCount(0);
            expect(await findRule()).toBeUndefined();
            expect((await (await request.get('/api/interceptor/status')).json()).mockModeEnabled).toBe(status.mockModeEnabled);

            await page.locator('#tabHistory').click();
            await expect(page.locator('#historyTotalCount')).not.toHaveText('');
        } finally {
            const leftover = await findRule();
            if (leftover) await request.delete(`/api/interceptor/rule/${leftover.id}`);
        }
    });
});
