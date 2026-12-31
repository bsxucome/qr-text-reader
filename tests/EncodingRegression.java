package cn.qrtext.scanner;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;

// After build.ps1, run on the JVM with build/classes, ZXing Core and android.jar on the classpath.
public final class EncodingRegression {
    public static void main(String[] args) throws Exception {
        check("【设备检查】A-17\n数量 120", "GBK", false);
        check("中文", "GBK", false);
        check("设备状态：正常 😀", "GB18030", false);
        check("多行记录\n编号 A+7", "UTF-8", false);
        check("日本語テスト 東京", "Shift_JIS", false);
        check("Été café résumé", "ISO-8859-1", true);
        check("文字识别 ✅", "UTF-8", true);
    }

    private static void check(String expected, String charset, boolean marked) throws Exception {
        EnumMap<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        String input = expected;
        if (marked) {
            hints.put(EncodeHintType.CHARACTER_SET, charset);
        } else {
            // Omit the charset hint so the writer emits the original bytes without an ECI marker.
            input = new String(expected.getBytes(charset), StandardCharsets.ISO_8859_1);
        }
        int size = 360;
        BitMatrix qr = new QRCodeWriter().encode(input, BarcodeFormat.QR_CODE, size, size, hints);
        byte[] frame = new byte[size * size];
        for (int i = 0; i < frame.length; i++) {
            frame[i] = qr.get(i % size, i / size) ? 0 : (byte) 255;
        }
        QrDecoder.Scan result = new QrDecoder().frame(frame, size, size, 1f);
        if (result == null || !expected.equals(result.texts.get(0))) {
            throw new AssertionError("Wrong first result for " + charset + ", ECI=" + marked
                    + ": " + (result == null ? "unreadable" : result.texts));
        }
    }
}
