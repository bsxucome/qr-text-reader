package cn.qrtext.scanner;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

final class QrImage {
    final String mime;
    final String extension;
    final byte[] bytes;

    private QrImage(String mime, String extension, byte[] bytes) {
        this.mime = mime;
        this.extension = extension;
        this.bytes = bytes;
    }

    static QrImage fromPayload(String raw) {
        if (!raw.startsWith("data:image/") || raw.length() > 2953) return null;
        int comma = raw.indexOf(',');
        if (comma < 0) return null;
        String format = raw.substring(0, comma);
        try {
            switch (format) {
                case "data:image/png;base64":
                    return new QrImage("image/png", "png", decode(raw, comma));
                case "data:image/jpeg;base64":
                    return new QrImage("image/jpeg", "jpg", decode(raw, comma));
                case "data:image/webp;base64":
                    return new QrImage("image/webp", "webp", decode(raw, comma));
                default:
                    return null;
            }
        } catch (IllegalArgumentException invalidBase64) {
            return null;
        }
    }

    private static byte[] decode(String raw, int comma) {
        return Base64.decode(raw.substring(comma + 1), Base64.DEFAULT);
    }

    Bitmap preview() {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (!mime.equals(bounds.outMimeType) || bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 1024) {
            options.inSampleSize *= 2;
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }
}
