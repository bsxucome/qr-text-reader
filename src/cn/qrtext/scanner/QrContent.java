package cn.qrtext.scanner;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class QrContent {
    static final class Field {
        final String label;
        final String value;

        Field(String label, String value) {
            this.label = label;
            this.value = value;
        }
    }

    final String raw;
    final List<Field> fields = new ArrayList<>();

    QrContent(String raw) {
        this.raw = raw;
        String candidate = raw.trim();
        if (candidate.regionMatches(true, 0, "data:text/plain", 0, 15)) {
            int comma = candidate.indexOf(',');
            if (comma > 0) {
                String type = candidate.substring(5, comma).toLowerCase(Locale.ROOT);
                if (type.equals("text/plain") || type.startsWith("text/plain;")) {
                    String value = candidate.substring(comma + 1);
                    String decoded = decode(value, false);
                    if (type.endsWith(";base64")) {
                        try {
                            decoded = new String(android.util.Base64.decode(decoded,
                                    android.util.Base64.DEFAULT), StandardCharsets.UTF_8);
                        } catch (IllegalArgumentException invalidBase64) {
                            return;
                        }
                    }
                    if (!decoded.isEmpty()) {
                        fields.add(new Field("文本", decoded));
                    }
                }
            }
            return;
        }

        URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException invalid) {
            return;
        }
        if (uri.getRawAuthority() == null
                || !("https".equalsIgnoreCase(uri.getScheme())
                || "http".equalsIgnoreCase(uri.getScheme()))) {
            return;
        }
        addPairs(uri.getRawQuery(), true);
        String fragment = uri.getRawFragment();
        if (fragment != null && !fragment.isEmpty()) {
            int directive = fragment.indexOf(":~:");
            if (directive >= 0) {
                addPairs(fragment.substring(directive + 3), false);
            } else if (fragment.contains("=")) {
                addPairs(fragment, false);
            } else {
                addDecodedField("网址片段", fragment);
            }
        }
        addDecodedField("网址路径", uri.getRawPath());
    }

    private void addPairs(String query, boolean formEncoded) {
        if (query == null) {
            return;
        }
        for (String pair : query.split("&")) {
            int equals = pair.indexOf('=');
            if (equals >= 0 && equals < pair.length() - 1) {
                String name = decode(pair.substring(0, equals), formEncoded);
                fields.add(new Field(name.isEmpty() ? "参数值" : name,
                        decode(pair.substring(equals + 1), formEncoded)));
            }
        }
    }

    private void addDecodedField(String label, String encoded) {
        if (encoded != null) {
            String decoded = decode(encoded, false);
            if (!encoded.equals(decoded)) {
                fields.add(new Field(label, decoded));
            }
        }
    }

    private static String decode(String value, boolean formEncoded) {
        StringBuilder decoded = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            int octet = percentByte(value, index);
            if (octet < 0) {
                char character = value.charAt(index++);
                decoded.append(formEncoded && character == '+' ? ' ' : character);
                continue;
            }
            int start = index;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            while (octet >= 0) {
                bytes.write(octet);
                index += 3;
                octet = percentByte(value, index);
            }
            byte[] sequence = bytes.toByteArray();
            try {
                decoded.append(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(sequence)));
            } catch (CharacterCodingException invalidUtf8) {
                try {
                    decoded.append(Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(sequence)));
                } catch (CharacterCodingException invalidLegacy) {
                    decoded.append(value, start, index);
                }
            }
        }
        return decoded.toString();
    }

    private static int percentByte(String value, int index) {
        if (index + 2 >= value.length() || value.charAt(index) != '%') {
            return -1;
        }
        int high = Character.digit(value.charAt(index + 1), 16);
        int low = Character.digit(value.charAt(index + 2), 16);
        return high >= 0 && low >= 0 ? high * 16 + low : -1;
    }
}
