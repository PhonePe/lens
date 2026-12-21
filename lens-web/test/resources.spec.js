import { test, expect } from '@playwright/test';
import { resourceStrings, resourceColors, resourceDimens, resourceExport } from './resources-fixture.mjs';

async function expectTabContent(page, data, key, label) {
    if (data.success) {
        await expect(page.locator('#rbRoot .rb-row')).toHaveCount(Math.min(data[key].length, 2000));
        if (key !== 'dimens') await expect(page.locator('#rbRoot')).toContainText(`${data[key].length} ${label}`);
    } else {
        await expect(page.locator('#rbRoot')).toContainText(data.error);
    }
}

test('Resources bundle loads strings, colors, dimens and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const strings = await (await request.get('/api/resources/strings')).json();
    const colors = await (await request.get('/api/resources/colors')).json();
    const response = await request.get('/api/resources/dimens');
    expect(response.ok()).toBe(true);
    const dimens = await response.json();
    expect(dimens.success).toBe(true);
    await page.goto('/section/resources');
    await expect(page).toHaveURL(/\/web\/resources\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Resources');
    await expect(page.locator('.rb-tab.active')).toContainText('Strings');
    await expectTabContent(page, strings, 'strings', 'strings');
    await page.locator('.rb-tab', { hasText: 'Colors' }).click();
    await expect(page.locator('.rb-tab.active')).toContainText('Colors');
    await expectTabContent(page, colors, 'colors', 'colors');
    await page.locator('.rb-tab', { hasText: 'Dimens' }).click();
    await expect(page.locator('.rb-tab.active')).toContainText('Dimens');
    await expectTabContent(page, dimens, 'dimens');
    if (!dimens.dimens.length) {
        await expect(page.locator('#rbRoot')).toContainText('This app defines no dimension resources.');
    }
    for (const asset of ['css/resourcesbrowser.css', 'js/resourcesbrowser.js']) {
        expect((await request.get(`/web/resources/${asset}`)).status()).toBe(200);
    }
    await expect(page.locator('#rbHelpPanel')).not.toHaveClass(/active/);
    await page.getByRole('button', { name: /How it works/ }).click();
    await expect(page.locator('#rbHelpPanel')).toHaveClass(/active/);
    await expect(page.locator('#rbHelpPanel')).toContainText('How Resources Browser Works');
    await page.locator('#rbOverlay').click({ position: { x: 5, y: 5 } });
    await expect(page.locator('#rbHelpPanel')).not.toHaveClass(/active/);
    await page.getByRole('button', { name: /Internals/ }).click();
    await expect(page.locator('#rbInternalsPanel')).toHaveClass(/active/);
    expect(errors).toEqual([]);
});

test('Resources filters, overrides, resets and exports through the API', async ({ page }) => {
    const strings = structuredClone(resourceStrings);
    const writes = [];
    await page.route('**/api/resources/strings', route => route.fulfill({ json: strings }));
    await page.route('**/api/resources/colors', route => route.fulfill({ json: resourceColors }));
    await page.route('**/api/resources/dimens', route => route.fulfill({ json: resourceDimens }));
    await page.route('**/api/resources/export', route => route.fulfill({ json: resourceExport }));
    await page.route('**/api/resources/override', route => {
        const body = route.request().postDataJSON();
        writes.push(['override', body]);
        if (body.value === 'fail') return route.fulfill({ json: { success: false, error: 'Override rejected' } });
        const entry = strings.strings.find(item => item.resName === body.resName);
        if (entry) Object.assign(entry, { overridden: true, overrideValue: body.value });
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/resources/reset', route => {
        const body = route.request().postDataJSON();
        writes.push(['reset', body]);
        for (const entry of strings.strings) {
            if (!body.resName || entry.resName === body.resName) delete entry.overridden;
        }
        return route.fulfill({ json: { success: true } });
    });
    page.on('dialog', dialog => dialog.accept());

    await page.goto('/section/resources');
    await expect(page.locator('#rbRoot')).toContainText('2 translated locale(s)');
    const appName = page.locator('.rb-row', { hasText: 'app_name' });
    await expect(appName).toContainText('Ejemplo de Lens');
    await expect(page.locator('.rb-row', { hasText: 'welcome_title' }).locator('.rb-badge-ov')).toHaveText('edited');

    await page.locator('#rbFilterInput').fill('retry');
    await page.locator('#rbFilterInput').press('Enter');
    await expect(page.locator('.rb-row')).toHaveCount(1);
    await expect(page.locator('#rbFilterInput')).toBeFocused();
    await page.getByRole('button', { name: /Clear/ }).click();
    await expect(page.locator('.rb-row')).toHaveCount(3);

    await appName.locator('input.rb-edit').fill('Lens Preview');
    await appName.getByRole('button', { name: '💾' }).click();
    await expect(page.locator('#rbToast')).toContainText('Saved');
    await expect(page.locator('.rb-row', { hasText: 'app_name' }).locator('.rb-badge-ov')).toHaveText('edited');
    await expect(page.locator('.rb-row', { hasText: 'app_name' }).locator('input.rb-edit')).toHaveValue('Lens Preview');

    await page.locator('.rb-row', { hasText: 'retry' }).locator('input.rb-edit').fill('fail');
    await page.locator('.rb-row', { hasText: 'retry' }).getByRole('button', { name: '💾' }).click();
    await expect(page.locator('#rbToast')).toContainText('Override rejected');

    await page.locator('.rb-row', { hasText: 'app_name' }).getByRole('button', { name: '↺' }).click();
    await expect(page.locator('#rbToast')).toContainText('Override removed');
    await expect(page.locator('.rb-row', { hasText: 'app_name' }).locator('.rb-badge-ov')).toHaveCount(0);

    await page.getByRole('button', { name: /Reset all overrides/ }).click();
    await expect(page.locator('#rbToast')).toContainText('All overrides cleared');
    await expect(page.locator('.rb-badge-ov')).toHaveCount(0);

    const download = page.waitForEvent('download');
    await page.getByRole('button', { name: /Export overrides as XML/ }).click();
    expect((await download).suggestedFilename()).toBe('resource_overrides.xml');
    await expect(page.locator('#rbToast')).toContainText('Exported 1 overrides');

    await page.locator('.rb-tab', { hasText: 'Colors' }).click();
    const brand = page.locator('.rb-row', { hasText: 'brand_primary' });
    await expect(brand).toContainText('dark');
    await brand.locator('input[type="color"]').fill('#112233');
    await expect(brand.locator('input.rb-edit')).toHaveValue('#112233');
    await brand.getByRole('button', { name: '💾' }).click();

    await page.locator('.rb-tab', { hasText: 'Dimens' }).click();
    const spacing = page.locator('.rb-row', { hasText: 'spacing_small' });
    await expect(spacing).toContainText('8.0 dp');
    await expect(spacing).toContainText('16.0 px');
    await spacing.locator('input.rb-edit').fill('20');
    await spacing.getByRole('button', { name: '💾' }).click();

    expect(writes).toEqual([
        ['override', { resName: 'example.lens:string/app_name', type: 'STRING', name: 'app_name', value: 'Lens Preview' }],
        ['override', { resName: 'example.lens:string/retry', type: 'STRING', name: 'retry', value: 'fail' }],
        ['reset', { resName: 'example.lens:string/app_name' }],
        ['reset', {}],
        ['override', { resName: 'example.lens:color/brand_primary', type: 'COLOR', name: 'brand_primary', value: '#112233' }],
        ['override', { resName: 'example.lens:dimen/spacing_small', type: 'DIMEN', name: 'spacing_small', value: '20' }]
    ]);
});

test('Resources surfaces non-JSON failures from loading and export APIs', async ({ page }) => {
    await page.route('**/api/resources/strings', route => route.fulfill({ json: resourceStrings }));
    await page.route('**/api/resources/export', route => route.fulfill({ status: 502, body: 'not JSON' }));
    await page.goto('/section/resources');
    await expect(page.locator('.rb-row')).toHaveCount(resourceStrings.strings.length);
    await page.getByRole('button', { name: /Export overrides as XML/ }).click();
    await expect(page.locator('#rbToast')).toContainText('Request failed (502)');
    await page.unroute('**/api/resources/strings');
    await page.route('**/api/resources/strings', route => route.fulfill({ status: 503, body: 'not JSON' }));
    await page.reload();
    await expect(page.locator('#rbRoot')).toContainText('Request failed (503)');
});

test('Resources overrides and restores a real string on Android', async ({ page, request }) => {
    const name = process.env.LENS_RESOURCES_TEST_STRING;
    test.skip(!process.env.LENS_URL || !name, 'Set LENS_RESOURCES_TEST_STRING to a string without an override');
    const original = (await (await request.get('/api/resources/strings')).json()).strings.find(item => item.name === name);
    expect(original, `string ${name}`).toBeDefined();
    expect(original.overridden, `${name} must not already be overridden`).toBeFalsy();
    const value = `Lens e2e ${Date.now()}`;

    let overrideAttempted = false;
    try {
        await page.goto('/section/resources');
        const row = page.locator('.rb-row').filter({ has: page.locator('.rb-name', { hasText: new RegExp(`^${name}(\\s|$)`) }) });
        await row.locator('input.rb-edit').fill(value);
        overrideAttempted = true;
        await row.getByRole('button', { name: '💾' }).click();
        await expect(page.locator('#rbToast')).toContainText('Saved');
        await expect(row.locator('.rb-badge-ov')).toHaveText('edited');
        let current = (await (await request.get('/api/resources/strings')).json()).strings.find(item => item.name === name);
        expect(current).toMatchObject({ overridden: true, overrideValue: value });
        expect((await (await request.get('/api/resources/export')).json()).xml).toContain(value);

        await row.getByRole('button', { name: '↺' }).click();
        await expect(page.locator('#rbToast')).toContainText('Override removed');
        await expect(row.locator('.rb-badge-ov')).toHaveCount(0);
        current = (await (await request.get('/api/resources/strings')).json()).strings.find(item => item.name === name);
        expect(current.overridden).toBeFalsy();
        await expect(row.locator('input.rb-edit')).toHaveValue(original.default);
    } finally {
        if (overrideAttempted) {
            const response = await request.get('/api/resources/strings');
            expect(response.ok()).toBe(true);
            const current = (await response.json()).strings.find(item => item.resName === original.resName);
            expect(current).toBeTruthy();
            if (current.overridden) {
                expect(current.overrideValue, 'Refusing to reset an override changed outside this test').toBe(value);
                const reset = await request.post('/api/resources/reset', { data: { resName: original.resName } });
                expect(reset.ok()).toBe(true);
                expect((await reset.json()).success).toBe(true);
            }
        }
    }
});
