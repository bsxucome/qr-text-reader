package cn.qrtext.scanner;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

final class QrDecoder {
    static final class Scan {
        final ArrayList<String> encodings;
        final ArrayList<String> texts;

        Scan(String encoding, String text) {
            encodings = new ArrayList<>();
            texts = new ArrayList<>();
            add(encoding, text);
        }

        Scan(ArrayList<String> encodings, ArrayList<String> texts) {
            this.encodings = encodings;
            this.texts = texts;
        }

        void add(String encoding, String text) {
            if (!texts.contains(text)) {
                encodings.add(encoding);
                texts.add(text);
            }
        }
    }

    private final QRCodeReader reader = new QRCodeReader();

    Scan frame(byte[] bytes, int width, int height, float zoom) {
        int cropWidth = Math.max(1, Math.round(width / zoom));
        int cropHeight = Math.max(1, Math.round(height / zoom));
        return decode(new PlanarYUVLuminanceSource(bytes, width, height,
                (width - cropWidth) / 2, (height - cropHeight) / 2,
                cropWidth, cropHeight, false));
    }

    Scan image(InputStream stream, int sampleSize) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        Bitmap bitmap = BitmapFactory.decodeStream(stream, null, options);
        if (bitmap == null) {
            return null;
        }
        try {
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            return decode(new RGBLuminanceSource(width, height, pixels));
        } finally {
            bitmap.recycle();
        }
    }

    static int sampleSize(InputStream stream) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(stream, null, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Unsupported image");
        }
        int sample = 1;
        while ((long) bounds.outWidth * bounds.outHeight / sample / sample > 6_000_000L) {
            sample *= 2;
        }
        return sample;
    }

    private Scan decode(LuminanceSource source) {
        for (LuminanceSource attempt : new LuminanceSource[] {source, source.invert()}) {
            try {
                BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(attempt));
                Result decoded = reader.decode(bitmap,
                        Collections.singletonMap(DecodeHintType.TRY_HARDER, Boolean.TRUE));
                return withLegacyEncodings(bitmap, decoded);
            } catch (ReaderException unreadable) {
                reader.reset();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Scan withLegacyEncodings(BinaryBitmap bitmap, Result decoded) {
        String original = decoded.getText();
        Scan scan = new Scan("自动识别", original);
        String type = (String) decoded.getResultMetadata().get(ResultMetadataType.SYMBOLOGY_IDENTIFIER);
        List<byte[]> segments = (List<byte[]>) decoded.getResultMetadata().get(ResultMetadataType.BYTE_SEGMENTS);
        if (!"]Q1".equals(type) || segments == null || validText(segments, StandardCharsets.UTF_8)) {
            return scan;
        }
        EnumMap<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, true);
        for (String encoding : new String[] {"GB18030", "windows-31j"}) {
            try {
                if (validText(segments, Charset.forName(encoding))) {
                    hints.put(DecodeHintType.CHARACTER_SET, encoding);
                    String candidate = reader.decode(bitmap, hints).getText();
                    boolean chinese = encoding.equals("GB18030");
                    String label = chinese ? "简体中文 · GBK" : "日文 · Shift JIS";
                    if (chinese && preferChinese(original, candidate)) {
                        scan = new Scan(label, candidate);
                        scan.add("原始解码", original);
                    } else {
                        scan.add(label, candidate);
                    }
                }
            } catch (IllegalArgumentException | ReaderException unsupported) {
                reader.reset();
            }
        }
        return scan;
    }

    // An unmarked GBK byte sequence can also look like Latin-1 or half-width kana.
    // Prefer a lossless reading over replacement characters, then compare Han content.
    private static boolean preferChinese(String original, String candidate) {
        int suspect = 0;
        for (int i = 0; i < original.length(); i++) {
            char c = original.charAt(i);
            if (c == '\uFFFD') {
                return candidate.indexOf('\uFFFD') < 0;
            }
            if ((c >= '\u0080' && c <= '\u00FF') || (c >= '\uFF61' && c <= '\uFF9F')) {
                suspect++;
            }
        }
        return suspect >= 2 && countHan(candidate) > countHan(original);
    }

    private static int countHan(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4E00' && c <= '\u9FFF') {
                count++;
            }
        }
        return count;
    }

    private static boolean validText(List<byte[]> segments, Charset charset) {
        try {
            for (byte[] segment : segments) {
                charset.newDecoder().decode(ByteBuffer.wrap(segment));
            }
            return true;
        } catch (CharacterCodingException invalid) {
            return false;
        }
    }
}
