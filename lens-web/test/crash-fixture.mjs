const now = Date.now();
const older = Date.UTC(2025, 0, 10, 8, 15);

const crashLog = (time, exception, message, frames, cause = '') => [
    `Time: ${new Date(time).toString()}`,
    'Thread: main',
    `Exception: ${exception}`,
    `Message: ${message}`,
    'StackTrace:',
    `${exception}: ${message}`,
    ...frames.map(frame => `\tat ${frame}`),
    ...(cause ? [cause] : [])
].join('\n');

export const crashLogs = [
    {
        timestamp: String(now),
        formattedTime: '2026-11-21 10:00:00',
        log: crashLog(now, 'java.lang.IllegalStateException', 'Checkout state missing',
            ['com.lens.example.CheckoutViewModel.submit(CheckoutViewModel.kt:42)', 'android.os.Handler.dispatchMessage(Handler.java:106)'],
            'Caused by: java.lang.NullPointerException: cart was null')
    },
    {
        timestamp: String(older),
        formattedTime: '2025-01-10 08:15:00',
        log: crashLog(older, 'java.lang.OutOfMemoryError', 'Failed to allocate bitmap',
            ['com.lens.example.ImageLoader.decode(ImageLoader.kt:88)'])
    }
];
