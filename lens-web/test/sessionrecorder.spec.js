import { randomUUID } from 'node:crypto';
import { test, expect } from '@playwright/test';

test('Session Recorder saves and opens a recording with screenshots on Android', async ({ page, request }) => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');
    const featuresResponse = await request.get('/api/lens/features');
    expect(featuresResponse.status()).toBe(200);
    const { features } = await featuresResponse.json();
    test.skip(!features.some(feature => feature.id === 'sessionrecorder'), 'Session Recorder is not registered by this app');

    const initialStatus = await (await request.get('/api/sessions/status')).json();
    test.skip(initialStatus.isRecording || initialStatus.currentSession != null,
        'An existing recording, including a paused session, must not be interrupted');
    const name = `Lens E2E ${randomUUID()}`;
    const dialogs = [];
    page.on('dialog', async dialog => {
        dialogs.push(dialog.message());
        await dialog.dismiss();
    });
    let sessionId;
    try {
        await page.goto('/section/sessionrecorder');
        await page.getByPlaceholder('Enter session name...').fill(name);
        const starting = page.waitForResponse('/api/sessions/start');
        await page.getByRole('button', { name: /Start Recording/ }).click();
        const started = await (await starting).json();
        expect(started.success).toBe(true);
        sessionId = started.sessionId;
        expect(sessionId).toBeTruthy();

        await expect.poll(async () => {
            const status = await (await request.get('/api/sessions/status')).json();
            return status.isRecording && status.isSharedPrefListenerActive &&
                status.currentSession?.sessionId === sessionId &&
                status.currentSession.sectionCount > 0;
        }, { timeout: 10000 }).toBe(true);

        const stopping = page.waitForResponse('/api/sessions/stop');
        await page.getByRole('button', { name: /Stop Recording/ }).click();
        const stopped = await (await stopping).json();
        expect(stopped.success).toBe(true);
        expect(stopped.sessionId).toBe(sessionId);
        await expect(page.locator('#sessionDetailContainer')).toBeVisible({ timeout: 10000 });
        await expect(page.locator('#sessionDetailName')).toHaveText(name);
        expect(dialogs).toEqual([]);

        const sessionResponse = await request.get(`/api/sessions/${sessionId}`);
        expect(sessionResponse.status()).toBe(200);
        const session = await sessionResponse.json();
        expect(session.status).toBe('STOPPED');
        const start = session.sections.find(section => section.markerLabel === 'session_start');
        const end = session.sections.find(section => section.markerLabel === 'session_end');
        expect(start).toBeDefined();
        expect(end).toBeDefined();
        expect((await request.get(`/api/sessions/${sessionId}/sections/${start.sectionId}/screenshot`)).status()).toBe(200);
        expect((await request.get(`/api/sessions/${sessionId}/sections/${end.sectionId}/screenshot`)).status()).toBe(200);
    } finally {
        if (sessionId) {
            const status = await (await request.get('/api/sessions/status')).json();
            if (status.currentSession?.sessionId === sessionId) {
                expect((await request.post('/api/sessions/stop')).ok()).toBe(true);
            }
            for (let attempt = 0; attempt < 20; attempt++) {
                const response = await request.get(`/api/sessions/${sessionId}`);
                if (response.ok() && (await response.json()).status === 'STOPPED') break;
                await new Promise(resolve => setTimeout(resolve, 250));
            }
            expect((await request.delete(`/api/sessions/${sessionId}`)).ok()).toBe(true);
        }
    }
});
