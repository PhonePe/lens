import { test, expect } from '@playwright/test';

async function requireContracts(request) {
    const response = await request.get('/api/lens/features');
    expect(response.status()).toBe(200);
    const { features } = await response.json();
    test.skip(!features.some(feature => feature.id === 'contracts'), 'Contracts is not registered by this app');
}

test('Contracts displays response bodies as text', async ({ page, request }) => {
    test.skip(!process.env.LENS_URL, 'Requires the app-provided Contracts page');
    await requireContracts(request);
    const body = JSON.stringify({ message: '<img src=x onerror="window.__contractXss = true">' });
    await page.addInitScript(() => { window.__contractXss = false; });
    await page.route('**/api/contracts/validate', route => route.fulfill({
        json: { isValid: true, statusCode: 200, responseBody: body, errors: [], missingFields: [], typeMismatches: [] }
    }));
    await page.goto('/section/contracts');
    await page.locator('#lvUrl').fill('http://127.0.0.1/unused');
    await page.locator('#lvExpected').fill('{}');
    await page.locator('#lvBtn').click();
    await page.locator('#lvResult summary', { hasText: 'Full Response' }).click();
    await expect(page.locator('#lvResult pre')).toHaveText(body);
    await expect(page.locator('#lvResult img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__contractXss)).toBe(false);
});

test('Contracts validates live responses and runs a bulk suite on Android', async ({ page, request }) => {
    const url = process.env.LENS_CONTRACT_TEST_URL;
    test.skip(!process.env.LENS_URL || !url, 'Requires a configured sample contract callback and test URL');
    await requireContracts(request);

    const expected = JSON.stringify({ appName: '', packageName: '', clicks: 0 });
    await page.goto('/section/contracts');
    await page.locator('#lvUrl').fill(url);
    await page.locator('#lvExpected').fill(expected);
    const validation = page.waitForResponse('/api/contracts/validate');
    await page.locator('#lvBtn').click();
    const result = await (await validation).json();
    expect(result).toMatchObject({ isValid: true, statusCode: 200 });
    expect(JSON.parse(result.responseBody)).toMatchObject({
        appName: expect.any(String),
        packageName: expect.any(String),
        clicks: expect.any(Number)
    });
    await expect(page.locator('#lvResult')).toContainText('Contract is VALID');
    await expect(page.locator('#lvResult')).toContainText('HTTP 200');
    await page.locator('#lvResult summary', { hasText: 'Full Response' }).click();
    await expect(page.locator('#lvResult pre')).toContainText('"packageName"');

    await page.locator('#lvExpected').fill(JSON.stringify({ appName: 0, missingField: '' }));
    await page.locator('#lvBtn').click();
    await expect(page.locator('#lvResult')).toContainText('Contract is INVALID');
    await expect(page.locator('#lvResult')).toContainText('missingField');
    await expect(page.locator('#lvResult')).toContainText('appName: expected number, got string');

    await page.locator('#tabBulk').click();
    await page.getByRole('button', { name: '➕ Add API' }).click();
    await page.locator('#beUrl').fill(url);
    await page.locator('#beExpected').fill(expected);
    await page.locator('#bulkFormModal').getByRole('button', { name: 'Save' }).click();
    await expect(page.locator('#bulkSuiteList')).toContainText(url);
    await page.getByRole('button', { name: '▶️ Run All' }).click();
    await expect(page.locator('#bulkResultsHeader')).toContainText('Completed 1 API call(s)');
    await expect(page.locator('#bulkResults')).toContainText('PASS');
    await expect(page.locator('#bulkResults')).toContainText('HTTP 200');
});
