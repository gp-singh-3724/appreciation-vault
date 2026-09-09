/**
 * Client-side image compression, before anything leaves the phone.
 * TECH.md §5 lists it on the contributor line for a reason.
 *
 * The contributor is on an Indian mobile network, holding a 4 MB photo from a
 * camera roll, with maybe two minutes of patience. Uploading the original costs
 * them thirty seconds of a flaky connection and costs us the bandwidth; a
 * 1600px re-encode costs a fraction of a second of CPU and is indistinguishable
 * inside a card.
 *
 * DESIGN.md §10 governs what this is allowed to do to the picture:
 *
 *   - NEVER CROP. Scale only, aspect preserved. §10 is explicit — "never crop
 *     faces" — and a square thumbnailer is exactly how faces get cropped.
 *   - HANDLE TALL THIN IMAGES. A saved chat screenshot is a supported item type
 *     and it is the wrong shape for a card. Bounding the LONG edge (rather than
 *     the width) keeps a 9:21 screenshot legible instead of shrinking it to a
 *     stripe.
 *   - Real photographs from real phones: EXIF orientation is honoured through
 *     `imageOrientation: 'from-image'`, or the picture arrives on its side.
 *
 * No dependency. `createImageBitmap` + `<canvas>` are in every browser this
 * flow targets, and a WhatsApp in-app browser is not a place to be loading a
 * 40 kB imaging library over the same connection this exists to spare.
 */

/** Long edge, in device-independent pixels. Well above what a card ever needs. */
const MAX_EDGE = 1600;

/** Stop re-encoding once under this. Roughly two seconds on a slow 3G uplink. */
const TARGET_BYTES = 700 * 1024;

/** Anything larger than this is refused before it is decoded, to protect memory. */
export const MAX_INPUT_BYTES = 25 * 1024 * 1024;

/** Quality ladder. Stops at the first rung under budget; the last rung always ships. */
const QUALITY_STEPS = [0.82, 0.7, 0.58, 0.45];

export interface CompressedImage {
	blob: Blob;
	mime: string;
	width: number;
	height: number;
	/** Object URL for the preview. The caller owns it and must revoke it. */
	previewUrl: string;
}

export class NotAnImage extends Error {}

function canEncode(mime: string): boolean {
	const canvas = document.createElement('canvas');
	canvas.width = 1;
	canvas.height = 1;
	return canvas.toDataURL(mime).startsWith(`data:${mime}`);
}

function toBlob(canvas: HTMLCanvasElement, mime: string, quality: number): Promise<Blob | null> {
	return new Promise((resolve) => canvas.toBlob(resolve, mime, quality));
}

export async function compressImage(file: File): Promise<CompressedImage> {
	if (!file.type.startsWith('image/') || file.size > MAX_INPUT_BYTES) {
		throw new NotAnImage(file.type);
	}

	// `from-image` is the whole reason for createImageBitmap over an <img>: a
	// photo taken in portrait carries its rotation in EXIF, and drawing it
	// without this lands it on its side.
	const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });

	try {
		const longEdge = Math.max(bitmap.width, bitmap.height);
		const scale = longEdge > MAX_EDGE ? MAX_EDGE / longEdge : 1;
		const width = Math.max(1, Math.round(bitmap.width * scale));
		const height = Math.max(1, Math.round(bitmap.height * scale));

		const canvas = document.createElement('canvas');
		canvas.width = width;
		canvas.height = height;
		const ctx = canvas.getContext('2d', { alpha: false });
		if (!ctx) throw new NotAnImage('no 2d context');
		ctx.imageSmoothingQuality = 'high';
		ctx.drawImage(bitmap, 0, 0, width, height);

		// WebP where it exists: roughly a third smaller than JPEG at the same
		// perceived quality, which is a third less of the contributor's data.
		const mime = canEncode('image/webp') ? 'image/webp' : 'image/jpeg';

		let blob: Blob | null = null;
		for (const quality of QUALITY_STEPS) {
			blob = await toBlob(canvas, mime, quality);
			if (blob && blob.size <= TARGET_BYTES) break;
		}
		// A photo that will not get under budget still ships. Refusing it here
		// would be a block on the attachment, and the attachment is optional
		// precisely so that nothing about it can cost us the message.
		if (!blob) throw new NotAnImage('encode failed');

		return { blob, mime, width, height, previewUrl: URL.createObjectURL(blob) };
	} finally {
		bitmap.close();
	}
}
