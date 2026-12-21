import { randomUUID } from 'node:crypto';
import { test, expect } from '@playwright/test';

test('Workflow URL labels appear in the card and editor', async ({ page, request }) => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');
    const featuresResponse = await request.get('/api/lens/features');
    expect(featuresResponse.status()).toBe(200);
    const { features } = await featuresResponse.json();
    test.skip(!features.some(feature => feature.id === 'workflows'), 'Workflows are not registered by this app');

    const id = `lens-e2e-${randomUUID()}`;
    const name = `Lens E2E ${id}`;
    const before = await (await request.get('/api/workflows')).json();
    expect(before.some(workflow => workflow.id === id)).toBe(false);
    try {
        const created = await request.post('/api/workflow', {
            data: {
                id,
                name,
                enabled: false,
                method: 'GET',
                urlPattern: '/lens-e2e/{{itemId}}/{{<tag>}}',
                urlLabels: [
                    { name: 'itemId', source: 'url_path', path: '' },
                    { name: '<tag>', source: 'url_path', path: '' }
                ],
                responseTemplate: '{}',
                responseCode: 200
            }
        });
        expect(created.status()).toBe(200);
        expect((await created.json()).success).toBe(true);

        await page.goto('/section/workflows');
        const card = page.locator(`#card-${id}`);
        await expect(card).toBeVisible();
        const labels = card.locator('.wf-detail-row').filter({ hasText: 'URL Labels' }).locator('.wf-chip');
        await expect(labels).toHaveText(['{{itemId}}', '{{<tag>}}']);
        await expect(labels.locator('tag')).toHaveCount(0);

        await card.getByRole('button', { name: /Edit/ }).click();
        const editorLabels = page.locator('#urlLabelChips .wf-chip');
        await expect(editorLabels).toHaveText(['{{itemId}}', '{{<tag>}}']);
        await expect(editorLabels.locator('tag')).toHaveCount(0);
    } finally {
        const deleted = await request.delete(`/api/workflow/${id}`);
        expect(deleted.status()).toBe(200);
        expect((await deleted.json()).success).toBe(true);
    }
});
