import { test, expect } from '@playwright/test';

const payload = { name: 'Lens', tags: ['debug', 'inspect'], nested: { note: 'line one\nline two' } };
const pretty = JSON.stringify(payload, null, 2);
const minified = JSON.stringify(payload);

async function requireJsonTools(request) {
    const navigation = await (await request.get('/api/lens/features')).json();
    test.skip(!navigation.features.some(feature => feature.id === 'jsontools'), 'JSON Tools is disabled in this app');
}

test.beforeEach(async ({ request }) => {
    await requireJsonTools(request);
});

test('JSON Tools bundle loads its editor and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto('/section/jsontools');
    await expect(page).toHaveURL(/\/web\/jsontools\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('JSON Tools');
    await expect(page.locator('h1')).toHaveText('🔧 JSON & Tools');
    await expect(page.locator('#statusBar')).toHaveText('Paste or type JSON in the left panel');
    await expect(page.locator('#outputPlaceholder')).toHaveText('Output will appear here...');
    await expect(page.locator('#outputTable')).toBeHidden();
    await expect(page.locator('#jsonInfo')).toBeHidden();
    await expect(page.getByRole('button', { name: '📋 Load Sample' })).toBeVisible();
    for (const asset of ['css/jsontools.css', 'js/jsontools.js']) {
        expect((await request.get(`/web/jsontools/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('JSON Tools validates, beautifies, minifies, searches, jumps and copies', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await page.goto('/section/jsontools');
    const input = page.locator('#inputJson');
    const outputLines = page.locator('#outputTable tr.output-line');
    const toast = text => page.locator('body > div', { hasText: text }).last();

    await page.getByRole('button', { name: '✓ Validate JSON' }).click();
    await expect(toast('Please enter JSON to validate')).toBeVisible();

    await input.fill(minified);
    await expect(page.locator('#statusBar')).toHaveText('✓ Valid JSON');
    await page.getByRole('button', { name: '✓ Validate JSON' }).click();
    await expect(page.locator('#jsonInfo')).toBeVisible();
    await expect(page.locator('#jsonInfo .stat-value')).toHaveText(['Object{3}', '3', `${minified.length} B`, '1']);
    await expect(outputLines).toHaveCount(pretty.split('\n').length);

    await page.getByRole('button', { name: '✨ Beautify JSON' }).click();
    await expect(input).toHaveValue(pretty);
    await expect(page.locator('#inputLineNumbers > div')).toHaveCount(pretty.split('\n').length);
    await expect(page.locator('#statusBar')).toHaveText('✓ JSON beautified successfully');

    await page.locator('#searchInput').fill('inspect');
    await page.getByRole('button', { name: '🔍 Search' }).click();
    await expect(page.locator('#searchCount')).toHaveText('1 / 1');
    await page.locator('#searchOutput_radio').check();
    await page.locator('#searchInput').fill('"');
    await page.locator('#searchInput').press('Enter');
    await expect(page.locator('#searchCount')).toHaveText(/^1 \/ \d+$/);
    await page.getByRole('button', { name: '↓' }).click();
    await expect(page.locator('#searchCount')).toHaveText(/^2 \/ \d+$/);
    await page.getByRole('button', { name: '↑' }).click();
    await expect(page.locator('#searchCount')).toHaveText(/^1 \/ \d+$/);

    await page.locator('#lineNumberInput').fill('4');
    await page.getByRole('button', { name: 'Go', exact: true }).click();
    await expect(toast('Jumped to line 4')).toBeVisible();
    await page.locator('#lineNumberInput').fill('99');
    await page.locator('#lineNumberInput').press('Enter');
    await expect(toast('Line 99 not found')).toBeVisible();

    await page.getByRole('button', { name: '📋 Copy' }).click();
    await expect(toast('✓ Copied to clipboard!')).toBeVisible();
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(pretty);

    await page.getByRole('button', { name: '📦 Minify JSON' }).click();
    await expect(input).toHaveValue(minified);
    await expect(outputLines).toHaveCount(1);
    await expect(page.locator('#statusBar')).toHaveText(new RegExp(`^✓ Minified: ${pretty.length} → ${minified.length} bytes`));

    await page.getByRole('button', { name: '🗑️ Clear' }).click();
    await expect(input).toHaveValue('');
    await expect(page.locator('#outputTable')).toBeHidden();
    await expect(page.locator('#outputPlaceholder')).toHaveText('Output will appear here...');
    await expect(page.locator('#jsonInfo')).toBeHidden();
    await expect(page.locator('#searchCount')).toHaveText('0 matches');
});

test('JSON Tools reports invalid JSON and loads the sample', async ({ page }) => {
    await page.goto('/section/jsontools');
    await page.locator('#inputJson').fill('{"broken": }');
    await expect(page.locator('#statusBar')).toContainText('✗ Invalid JSON:');
    await page.getByRole('button', { name: '✓ Validate JSON' }).click();
    const error = page.locator('#outputPlaceholder');
    await expect(error).toContainText('Please check your JSON syntax.');
    expect(await error.textContent()).toMatch(/^Error: .+\n\nPlease check your JSON syntax\.$/);
    await expect(page.locator('#outputTable')).toBeHidden();
    await expect(page.locator('#jsonInfo')).toBeHidden();

    await page.getByRole('button', { name: '📋 Load Sample' }).click();
    await expect(page.locator('#inputJson')).toHaveValue(/"name": "John Doe"/);
    await expect(page.locator('#statusBar')).toHaveText('✓ JSON beautified successfully');
    await expect(page.locator('#outputTable tr.output-line')).toHaveCount(16);
});
