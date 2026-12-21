import { deflateSync } from 'node:zlib';

export const screenMirrorMetadata = {
    widthPixels: 540, heightPixels: 1200, density: 1.5, densityDpi: 240, scaledDensity: 1.5,
    xdpi: 240, ydpi: 240, widthDp: 360, heightDp: 800
};

export const screenTopColor = [0x21, 0x96, 0xf3];
export const screenBottomColor = [0x4c, 0xaf, 0x50];

const crcTable = Array.from({ length: 256 }, (_, n) => {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    return c >>> 0;
});

const crc32 = bytes => {
    let c = 0xffffffff;
    for (const byte of bytes) c = crcTable[(c ^ byte) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
};

const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const length = Buffer.alloc(4);
    length.writeUInt32BE(data.length);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(crc32(body));
    return Buffer.concat([length, body, crc]);
};

function screenPng() {
    const { widthPixels: width, heightPixels: height } = screenMirrorMetadata;
    const header = Buffer.alloc(13);
    header.writeUInt32BE(width, 0);
    header.writeUInt32BE(height, 4);
    header.set([8, 2, 0, 0, 0], 8);
    const rows = [];
    for (let y = 0; y < height; y++) {
        const color = y < height / 2 ? screenTopColor : screenBottomColor;
        rows.push(Buffer.from([0, ...Array.from({ length: width }, () => color).flat()]));
    }
    return Buffer.concat([
        Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
        chunk('IHDR', header),
        chunk('IDAT', deflateSync(Buffer.concat(rows))),
        chunk('IEND', Buffer.alloc(0))
    ]);
}

export const screenMirrorPng = screenPng();
