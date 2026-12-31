package com.artem389.musicplayer.data;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

public final class EmbeddedLyricsParser {
    private static final int MAX_TAG_BYTES = 16 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;
    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");

    private EmbeddedLyricsParser() {
    }

    public static String readId3v2(InputStream input) throws IOException {
        byte[] header = new byte[10];
        readFully(input, header, 0, header.length);
        if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') {
            return null;
        }
        int major = header[3] & 0xFF;
        int flags = header[5] & 0xFF;
        if (major < 2 || major > 4) {
            return null;
        }
        int size = synchsafe(header, 6);
        if (size <= 0 || size > MAX_TAG_BYTES) {
            return null;
        }
        byte[] payload = new byte[size];
        readFully(input, payload, 0, size);
        if ((flags & 0x80) != 0) {
            payload = removeUnsynchronization(payload);
        }
        int offset = 0;
        if ((flags & 0x40) != 0 && payload.length >= 4) {
            int extendedSize = major == 4
                    ? synchsafe(payload, 0)
                    : readInt(payload, 0);
            int skip = major == 4 ? extendedSize : extendedSize + 4;
            if (skip > 0 && skip < payload.length) {
                offset = skip;
            }
        }
        String text = parseFrames(payload, offset, major);
        if (text != null) {
            return text;
        }
        return scanFrames(payload, major);
    }

    public static String readFlac(InputStream input) throws IOException {
        byte[] magic = new byte[4];
        readFully(input, magic, 0, magic.length);
        if (!"fLaC".equals(new String(magic, StandardCharsets.ISO_8859_1))) {
            return null;
        }
        while (true) {
            byte[] blockHeader = new byte[4];
            readFully(input, blockHeader, 0, blockHeader.length);
            boolean last = (blockHeader[0] & 0x80) != 0;
            int type = blockHeader[0] & 0x7F;
            int length = ((blockHeader[1] & 0xFF) << 16)
                    | ((blockHeader[2] & 0xFF) << 8)
                    | (blockHeader[3] & 0xFF);
            if (type == 4) {
                if (length <= 0 || length > MAX_TAG_BYTES) {
                    return null;
                }
                byte[] block = new byte[length];
                readFully(input, block, 0, block.length);
                return parseVorbisComment(block, 0, block.length);
            }
            skipFully(input, length);
            if (last) {
                return null;
            }
        }
    }

    public static String readOgg(InputStream input) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        int packetIndex = 0;
        long totalRead = 0;
        byte[] pageHeader = new byte[27];
        while (totalRead < MAX_TAG_BYTES) {
            readFully(input, pageHeader, 0, pageHeader.length);
            totalRead += pageHeader.length;
            if (pageHeader[0] != 'O' || pageHeader[1] != 'g' || pageHeader[2] != 'g'
                    || pageHeader[3] != 'S') {
                return null;
            }
            int segmentCount = pageHeader[26] & 0xFF;
            byte[] segments = new byte[segmentCount];
            readFully(input, segments, 0, segments.length);
            totalRead += segments.length;
            int payloadSize = 0;
            for (byte segment : segments) {
                payloadSize += segment & 0xFF;
            }
            byte[] payload = new byte[payloadSize];
            readFully(input, payload, 0, payload.length);
            totalRead += payload.length;

            int position = 0;
            for (byte segment : segments) {
                int length = segment & 0xFF;
                if (length > 0) {
                    packet.write(payload, position, length);
                }
                position += length;
                if (length < 255) {
                    packetIndex++;
                    byte[] completePacket = packet.toByteArray();
                    packet.reset();
                    if (packetIndex == 2) {
                        return parseOggComment(completePacket);
                    }
                }
            }
        }
        return null;
    }

    public static String readMp4(FileChannel channel) throws IOException {
        long size = channel.size();
        if (size <= 8) {
            return null;
        }
        long position = 0;
        while (position + 8 <= size) {
            byte[] header = readBytes(channel, position, 8);
            if (header == null) {
                return null;
            }
            long atomSize = readUInt32(header, 0);
            String type = new String(header, 4, 4, StandardCharsets.ISO_8859_1);
            long headerSize = 8;
            if (atomSize == 1) {
                byte[] extended = readBytes(channel, position + 8, 8);
                if (extended == null) {
                    return null;
                }
                atomSize = readLong(extended, 0);
                headerSize = 16;
            } else if (atomSize == 0) {
                atomSize = size - position;
            }
            if (atomSize < headerSize || position + atomSize > size) {
                return null;
            }
            if ("moov".equals(type)) {
                String text = findMp4Lyrics(channel, position + headerSize, position + atomSize);
                if (text != null) {
                    return text;
                }
                return null;
            }
            position += atomSize;
        }
        return null;
    }

    private static String findMp4Lyrics(FileChannel channel, long start, long end)
            throws IOException {
        long position = start;
        while (position + 8 <= end) {
            byte[] header = readBytes(channel, position, 8);
            if (header == null) {
                return null;
            }
            long atomSize = readUInt32(header, 0);
            String type = new String(header, 4, 4, StandardCharsets.ISO_8859_1);
            long headerSize = 8;
            if (atomSize == 1) {
                byte[] extended = readBytes(channel, position + 8, 8);
                if (extended == null) {
                    return null;
                }
                atomSize = readLong(extended, 0);
                headerSize = 16;
            } else if (atomSize == 0) {
                atomSize = end - position;
            }
            if (atomSize < headerSize || position + atomSize > end) {
                return null;
            }
            long atomEnd = position + atomSize;
            if ("\u00A9lyr".equals(type)) {
                String text = readMp4Data(channel, position + headerSize, atomEnd);
                if (text != null) {
                    return text;
                }
            } else if ("udta".equals(type) || "ilst".equals(type) || "moov".equals(type)) {
                String text = findMp4Lyrics(channel, position + headerSize, atomEnd);
                if (text != null) {
                    return text;
                }
            } else if ("meta".equals(type)) {
                String text = findMp4Lyrics(channel, position + headerSize + 4, atomEnd);
                if (text == null) {
                    text = findMp4Lyrics(channel, position + headerSize, atomEnd);
                }
                if (text != null) {
                    return text;
                }
            }
            position = atomEnd;
        }
        return null;
    }

    private static String readMp4Data(FileChannel channel, long start, long end)
            throws IOException {
        long position = start;
        while (position + 8 <= end) {
            byte[] header = readBytes(channel, position, 8);
            if (header == null) {
                return null;
            }
            long atomSize = readUInt32(header, 0);
            String type = new String(header, 4, 4, StandardCharsets.ISO_8859_1);
            long headerSize = 8;
            if (atomSize == 1) {
                byte[] extended = readBytes(channel, position + 8, 8);
                if (extended == null) {
                    return null;
                }
                atomSize = readLong(extended, 0);
                headerSize = 16;
            } else if (atomSize == 0) {
                atomSize = end - position;
            }
            if (atomSize < headerSize || position + atomSize > end) {
                return null;
            }
            if ("data".equals(type)) {
                long payloadStart = position + headerSize + 8;
                long payloadEnd = position + atomSize;
                if (payloadStart >= payloadEnd) {
                    return null;
                }
                int length = (int) Math.min(MAX_TEXT_BYTES, payloadEnd - payloadStart);
                byte[] data = readBytes(channel, payloadStart, length);
                if (data == null) {
                    return null;
                }
                return clean(new String(data, StandardCharsets.UTF_8));
            }
            position += atomSize;
        }
        return null;
    }

    private static String parseFrames(byte[] data, int offset, int major) {
        int headerSize = major == 2 ? 6 : 10;
        while (offset + headerSize <= data.length) {
            String id = frameId(data, offset, major);
            if (!isValidFrameId(id)) {
                return null;
            }
            int frameSize = frameSize(data, offset, major);
            if (frameSize <= 0) {
                offset += headerSize;
                continue;
            }
            int start = offset + headerSize;
            int end = start + frameSize;
            if (end < start || end > data.length) {
                return null;
            }
            String text = parseFrame(id, data, start, end);
            if (text != null && !text.trim().isEmpty()) {
                return text;
            }
            offset = end;
        }
        return null;
    }

    private static String scanFrames(byte[] data, int major) {
        int headerSize = major == 2 ? 6 : 10;
        String[] ids = major == 2
                ? new String[]{"ULT", "SLT", "COM", "TXX"}
                : new String[]{"USLT", "SYLT", "COMM", "TXXX"};
        for (int i = 0; i + headerSize <= data.length; i++) {
            for (String id : ids) {
                if (!matchesId(data, i, id)) {
                    continue;
                }
                int frameSize = frameSize(data, i, major);
                int start = i + headerSize;
                int end = start + frameSize;
                if (frameSize <= 0 || end < start || end > data.length) {
                    continue;
                }
                String text = parseFrame(id, data, start, end);
                if (text != null && !text.trim().isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    private static String parseFrame(String id, byte[] data, int start, int end) {
        if ("USLT".equals(id) || "ULT".equals(id)) {
            return parseUnsynchronizedLyrics(data, start, end);
        }
        if ("SYLT".equals(id) || "SLT".equals(id)) {
            return parseSynchronizedLyrics(data, start, end);
        }
        if ("COMM".equals(id) || "COM".equals(id)) {
            return parseComment(data, start, end);
        }
        if ("TXXX".equals(id) || "TXX".equals(id)) {
            return parseUserText(data, start, end);
        }
        return null;
    }

    private static String parseUnsynchronizedLyrics(byte[] data, int start, int end) {
        if (end - start < 5) {
            return null;
        }
        int encoding = data[start] & 0xFF;
        int descriptorStart = start + 4;
        int descriptorEnd = findTerminator(data, descriptorStart, end, encoding);
        if (descriptorEnd < 0) {
            return null;
        }
        int textStart = descriptorEnd + terminatorLength(encoding);
        return clean(decodeText(data, textStart, end, encoding));
    }

    private static String parseComment(byte[] data, int start, int end) {
        if (end - start < 5) {
            return null;
        }
        int encoding = data[start] & 0xFF;
        int descriptorStart = start + 4;
        int descriptorEnd = findTerminator(data, descriptorStart, end, encoding);
        if (descriptorEnd < 0) {
            return null;
        }
        String descriptor = decodeText(data, descriptorStart, descriptorEnd, encoding);
        if (!isLyricsDescriptor(descriptor)) {
            return null;
        }
        int textStart = descriptorEnd + terminatorLength(encoding);
        return clean(decodeText(data, textStart, end, encoding));
    }

    private static String parseUserText(byte[] data, int start, int end) {
        if (end - start < 2) {
            return null;
        }
        int encoding = data[start] & 0xFF;
        int descriptorStart = start + 1;
        int descriptorEnd = findTerminator(data, descriptorStart, end, encoding);
        if (descriptorEnd < 0) {
            return null;
        }
        String descriptor = decodeText(data, descriptorStart, descriptorEnd, encoding);
        if (!isLyricsDescriptor(descriptor)) {
            return null;
        }
        int valueStart = descriptorEnd + terminatorLength(encoding);
        String value = decodeText(data, valueStart, end, encoding);
        int separator = value.indexOf('\0');
        if (separator >= 0) {
            value = value.substring(0, separator);
        }
        return clean(value);
    }

    private static String parseSynchronizedLyrics(byte[] data, int start, int end) {
        if (end - start < 7) {
            return null;
        }
        int encoding = data[start] & 0xFF;
        int timestampFormat = data[start + 4] & 0xFF;
        int descriptorStart = start + 6;
        int descriptorEnd = findTerminator(data, descriptorStart, end, encoding);
        if (descriptorEnd < 0) {
            return null;
        }
        int position = descriptorEnd + terminatorLength(encoding);
        StringBuilder builder = new StringBuilder();
        while (position < end) {
            int textEnd = findTerminator(data, position, end, encoding);
            if (textEnd < 0) {
                break;
            }
            String text = decodeText(data, position, textEnd, encoding);
            position = textEnd + terminatorLength(encoding);
            if (position + 4 > end) {
                break;
            }
            long timestamp = readInt(data, position) & 0xFFFFFFFFL;
            position += 4;
            if (text.trim().isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            if (timestampFormat == 2) {
                builder.append('[').append(formatLrcTime(timestamp)).append(']');
            }
            builder.append(text);
        }
        return clean(builder.toString());
    }

    private static String parseVorbisComment(byte[] data, int offset, int end) {
        if (offset + 4 > end) {
            return null;
        }
        int vendorLength = readIntLe(data, offset);
        offset += 4;
        if (vendorLength < 0 || offset + vendorLength > end) {
            return null;
        }
        offset += vendorLength;
        if (offset + 4 > end) {
            return null;
        }
        int count = readIntLe(data, offset);
        offset += 4;
        if (count < 0) {
            return null;
        }
        for (int i = 0; i < count && offset + 4 <= end; i++) {
            int length = readIntLe(data, offset);
            offset += 4;
            if (length < 0 || offset + length > end) {
                break;
            }
            String comment = new String(data, offset, length, StandardCharsets.UTF_8);
            offset += length;
            int equals = comment.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String key = comment.substring(0, equals).trim().toUpperCase(Locale.ROOT);
            String value = comment.substring(equals + 1);
            if (isLyricsKey(key) && !value.trim().isEmpty()) {
                return value;
            }
        }
        return null;
    }

    private static String parseOggComment(byte[] packet) {
        if (packet.length >= 7
                && packet[0] == 3
                && "vorbis".equals(new String(packet, 1, 6, StandardCharsets.ISO_8859_1))) {
            return parseVorbisComment(packet, 7, packet.length);
        }
        if (packet.length >= 8
                && "OpusTags".equals(new String(packet, 0, 8, StandardCharsets.ISO_8859_1))) {
            return parseVorbisComment(packet, 8, packet.length);
        }
        return null;
    }

    private static String frameId(byte[] data, int offset, int major) {
        return new String(
                data,
                offset,
                major == 2 ? 3 : 4,
                StandardCharsets.ISO_8859_1
        );
    }

    private static int frameSize(byte[] data, int offset, int major) {
        if (major == 2) {
            return ((data[offset + 3] & 0xFF) << 16)
                    | ((data[offset + 4] & 0xFF) << 8)
                    | (data[offset + 5] & 0xFF);
        }
        if (major == 4) {
            return synchsafe(data, offset + 4);
        }
        return readInt(data, offset + 4);
    }

    private static boolean matchesId(byte[] data, int offset, String id) {
        if (offset + id.length() > data.length) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            if (data[offset + i] != (byte) id.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidFrameId(String id) {
        if (id == null || id.length() < 3) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char value = id.charAt(i);
            if (!((value >= 'A' && value <= 'Z') || (value >= '0' && value <= '9'))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLyricsDescriptor(String descriptor) {
        if (descriptor == null) {
            return false;
        }
        String lower = descriptor.toLowerCase(Locale.ROOT);
        return lower.contains("lyric") || lower.contains("текст") || lower.contains("songtext");
    }

    private static boolean isLyricsKey(String key) {
        return "LYRICS".equals(key)
                || "LYRIC".equals(key)
                || "UNSYNCEDLYRICS".equals(key)
                || "UNSYNCED LYRICS".equals(key)
                || "UNSYNCED_LYRICS".equals(key)
                || "SYNCEDLYRICS".equals(key)
                || "SYNCED LYRICS".equals(key);
    }

    private static int findTerminator(byte[] data, int start, int end, int encoding) {
        if (isUtf16(encoding)) {
            for (int i = start; i + 1 < end; i += 2) {
                if (data[i] == 0 && data[i + 1] == 0) {
                    return i;
                }
            }
        } else {
            for (int i = start; i < end; i++) {
                if (data[i] == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean isUtf16(int encoding) {
        return encoding == 1 || encoding == 2;
    }

    private static int terminatorLength(int encoding) {
        return isUtf16(encoding) ? 2 : 1;
    }

    private static String decodeText(byte[] data, int start, int end, int encoding) {
        if (start >= end) {
            return "";
        }
        if (encoding == 0) {
            return decodeLegacy(data, start, end);
        }
        Charset charset;
        if (encoding == 1) {
            charset = StandardCharsets.UTF_16;
        } else if (encoding == 2) {
            charset = StandardCharsets.UTF_16BE;
        } else {
            charset = StandardCharsets.UTF_8;
        }
        return decode(data, start, end, charset);
    }

    private static String decodeLegacy(byte[] data, int start, int end) {
        String latin = decode(data, start, end, StandardCharsets.ISO_8859_1);
        String cyrillic = decode(data, start, end, WINDOWS_1251);
        if (countCyrillic(cyrillic) > countLatinLetters(cyrillic)
                && countCyrillic(cyrillic) >= 2) {
            return cyrillic;
        }
        return latin;
    }

    private static String decode(byte[] data, int start, int end, Charset charset) {
        String text = new String(data, start, end - start, charset);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        int length = text.length();
        while (length > 0 && text.charAt(length - 1) == '\0') {
            length--;
        }
        return text.substring(0, length);
    }

    private static String clean(String text) {
        if (text == null) {
            return null;
        }
        String value = text.replace("\r\n", "\n").replace('\r', '\n').trim();
        return value.isEmpty() ? null : value;
    }

    private static int countCyrillic(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(text.charAt(i));
            if (block == Character.UnicodeBlock.CYRILLIC) {
                count++;
            }
        }
        return count;
    }

    private static int countLatinLetters(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (Character.isLetter(value)
                    && Character.UnicodeScript.of(value) == Character.UnicodeScript.LATIN) {
                count++;
            }
        }
        return count;
    }

    private static String formatLrcTime(long millis) {
        long totalSeconds = millis / 1000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        long centiseconds = (millis % 1000L) / 10L;
        return String.format(Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, centiseconds);
    }

    private static byte[] removeUnsynchronization(byte[] data) {
        byte[] result = new byte[data.length];
        int count = 0;
        for (int i = 0; i < data.length; i++) {
            result[count++] = data[i];
            if ((data[i] & 0xFF) == 0xFF && i + 1 < data.length && data[i + 1] == 0) {
                i++;
            }
        }
        return Arrays.copyOf(result, count);
    }

    private static int synchsafe(byte[] data, int offset) {
        return ((data[offset] & 0x7F) << 21)
                | ((data[offset + 1] & 0x7F) << 14)
                | ((data[offset + 2] & 0x7F) << 7)
                | (data[offset + 3] & 0x7F);
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    private static int readIntLe(byte[] data, int offset) {
        return (data[offset] & 0xFF)
                | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16)
                | ((data[offset + 3] & 0xFF) << 24);
    }

    private static long readUInt32(byte[] data, int offset) {
        return readInt(data, offset) & 0xFFFFFFFFL;
    }

    private static long readLong(byte[] data, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (data[offset + i] & 0xFFL);
        }
        return value;
    }

    private static byte[] readBytes(FileChannel channel, long position, int length)
            throws IOException {
        if (length < 0 || length > MAX_TAG_BYTES) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, position + buffer.position());
            if (read < 0) {
                return null;
            }
        }
        return buffer.array();
    }

    private static void readFully(InputStream input, byte[] buffer, int offset, int length)
            throws IOException {
        int count = 0;
        while (count < length) {
            int read = input.read(buffer, offset + count, length - count);
            if (read < 0) {
                throw new EOFException();
            }
            count += read;
        }
    }

    private static void skipFully(InputStream input, long length) throws IOException {
        long remaining = length;
        byte[] buffer = null;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
                continue;
            }
            if (buffer == null) {
                buffer = new byte[4096];
            }
            int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                throw new EOFException();
            }
            remaining -= read;
        }
    }
}
