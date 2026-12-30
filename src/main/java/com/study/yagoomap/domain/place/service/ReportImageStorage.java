package com.study.yagoomap.domain.place.service;

import com.study.yagoomap.global.error.ApiException;
import com.study.yagoomap.global.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Component
class ReportImageStorage {

    private static final Logger log = LoggerFactory.getLogger(ReportImageStorage.class);
    private static final long MAX_FILE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SOURCE_SIDE = 12_000;
    private static final long MAX_SOURCE_PIXELS = 40_000_000;
    private static final long MAX_PROGRESSIVE_PIXELS = 12_000_000;
    private static final int MAX_JPEG_SCANS = 30;
    private static final int MAX_OUTPUT_SIDE = 1600;
    private static final Duration DEFAULT_DECODE_WAIT = Duration.ofSeconds(10);
    private static final Pattern FILE_NAME = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg");

    private final Path directory;
    private final Duration decodeWait;
    private final Semaphore decodePermit = new Semaphore(1, true);

    @Autowired
    ReportImageStorage(@Value("${yagoomap.images.directory:data/images}") String directory) {
        this(directory, DEFAULT_DECODE_WAIT);
    }

    ReportImageStorage(String directory, Duration decodeWait) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.decodeWait = decodeWait;
    }

    String store(MultipartFile file) {
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ApiException(ErrorCode.CONTENT_TOO_LARGE, "사진은 장당 5MB 이하여야 합니다.");
        }
        validateJpeg(file);
        acquireDecodePermit();
        try {
            BufferedImage image = decode(file);
            String fileName = UUID.randomUUID() + ".jpg";
            Path path = path(fileName);

            try {
                Files.createDirectories(directory);
                Files.createFile(path);
                try (var output = Files.newOutputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    if (!ImageIO.write(image, "JPEG", output)) {
                        throw new IOException("JPEG writer is unavailable");
                    }
                } catch (IOException | RuntimeException | Error exception) {
                    delete(fileName);
                    throw exception;
                }
            } catch (IOException exception) {
                throw new UncheckedIOException("Could not store report photo", exception);
            } finally {
                image.flush();
            }
            return fileName;
        } finally {
            decodePermit.release();
        }
    }

    private void acquireDecodePermit() {
        try {
            if (!decodePermit.tryAcquire(decodeWait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, "사진 처리 요청이 많아 잠시 후 다시 시도해 주세요.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, "사진 처리 대기가 중단되었습니다. 잠시 후 다시 시도해 주세요.");
        }
    }

    byte[] read(String fileName) {
        try (var input = Files.newInputStream(path(fileName), LinkOption.NOFOLLOW_LINKS)) {
            return input.readAllBytes();
        } catch (NoSuchFileException exception) {
            throw new ApiException(ErrorCode.REPORT_IMAGE_NOT_FOUND);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read report photo", exception);
        }
    }

    void delete(String fileName) {
        try {
            Files.deleteIfExists(path(fileName));
        } catch (IOException | SecurityException exception) {
            log.warn("Could not delete report photo {}", fileName, exception);
        }
    }

    private Path path(String fileName) {
        if (!FILE_NAME.matcher(fileName).matches()) {
            throw new ApiException(ErrorCode.REPORT_IMAGE_NOT_FOUND);
        }
        return directory.resolve(fileName);
    }

    private static BufferedImage decode(MultipartFile file) {
        try (var source = file.getInputStream();
             var input = new MemoryCacheImageInputStream(source)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalidImage();
            }
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                boolean jpeg = "JPEG".equalsIgnoreCase(format);
                if (!jpeg && !"PNG".equalsIgnoreCase(format)) {
                    throw invalidImage();
                }
                reader.setInput(input, false, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw invalidImage();
                }
                if (width > MAX_SOURCE_SIDE || height > MAX_SOURCE_SIDE || (long) width * height > MAX_SOURCE_PIXELS) {
                    throw new ApiException(ErrorCode.CONTENT_TOO_LARGE, "사진의 가로·세로 크기가 제한을 초과했습니다.");
                }

                int orientation = readOrientation(input, file.getSize(), jpeg);
                var parameters = reader.getDefaultReadParam();
                int subsampling = Math.max(1, Math.max(width, height) / MAX_OUTPUT_SIDE);
                parameters.setSourceSubsampling(subsampling, subsampling, 0, 0);
                reader.addIIOReadWarningListener((sourceReader, warning) -> {
                    throw invalidImage();
                });
                BufferedImage decoded = reader.read(0, parameters);
                try {
                    return toRgb(decoded, orientation);
                } finally {
                    decoded.flush();
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException exception) {
            throw invalidImage();
        }
    }

    static void validateJpeg(MultipartFile file) {
        try (var input = new BufferedInputStream(file.getInputStream())) {
            int first = input.read();
            int second = input.read();
            if (first != 0xff || second != 0xd8) {
                return;
            }
            validateJpegMarkers(input);
        } catch (IOException exception) {
            throw invalidImage();
        }
    }

    private static void validateJpegMarkers(InputStream input) throws IOException {
        int scans = 0;
        boolean sawSof = false;
        int marker = nextMarker(input);

        while (marker != -1) {
            if (marker == 0xd9) { // EOI
                if (!sawSof || scans == 0) {
                    throw invalidImage();
                }
                return;
            }
            if (marker == 0xd8) { // 중복 SOI
                throw invalidImage();
            }
            if (isStandaloneMarker(marker)) {
                marker = nextMarker(input);
                continue;
            }

            int length = readUnsignedShort(input) - 2;
            if (length < 0) {
                throw invalidImage();
            }

            if (isSofMarker(marker)) {
                validateSof(input, length, isProgressiveSof(marker));
                sawSof = true;
                marker = nextMarker(input);
            } else if (marker == 0xda) { // SOS
                if (++scans > MAX_JPEG_SCANS) {
                    throw invalidImage();
                }
                input.skipNBytes(length);
                marker = skipEntropyData(input);
            } else {
                input.skipNBytes(length);
                marker = nextMarker(input);
            }
        }
        throw invalidImage();
    }

    private static void validateSof(InputStream input, int length, boolean progressive) throws IOException {
        if (length < 6) {
            throw invalidImage();
        }
        readUnsignedByte(input); // precision
        int height = readUnsignedShort(input);
        int width = readUnsignedShort(input);
        int components = readUnsignedByte(input);
        if (length < 6 + components * 3 || (components != 1 && components != 3) || width <= 0 || height <= 0) {
            throw invalidImage();
        }
        long pixels = (long) width * height;
        if (progressive && pixels > MAX_PROGRESSIVE_PIXELS) {
            throw new ApiException(ErrorCode.CONTENT_TOO_LARGE, "프로그레시브 JPEG 사진은 1,200만 화소 이하여야 합니다.");
        }
        if (width > MAX_SOURCE_SIDE || height > MAX_SOURCE_SIDE || pixels > MAX_SOURCE_PIXELS) {
            throw new ApiException(ErrorCode.CONTENT_TOO_LARGE, "사진의 가로·세로 크기가 제한을 초과했습니다.");
        }
        input.skipNBytes(length - 6);
    }

    private static int nextMarker(InputStream input) throws IOException {
        int value = input.read();
        if (value == -1) {
            return -1;
        }
        if (value != 0xff) {
            throw invalidImage();
        }
        do {
            value = input.read();
        } while (value == 0xff);
        if (value == -1 || value == 0x00) {
            throw invalidImage();
        }
        return value;
    }

    private static int skipEntropyData(InputStream input) throws IOException {
        int value;
        while ((value = input.read()) != -1) {
            if (value != 0xff) {
                continue;
            }
            do {
                value = input.read();
            } while (value == 0xff);
            if (value == -1) {
                return -1;
            }
            if (value == 0x00 || (value >= 0xd0 && value <= 0xd7)) {
                continue;
            }
            return value;
        }
        return -1;
    }

    private static boolean isStandaloneMarker(int marker) {
        return marker == 0x01 || (marker >= 0xd0 && marker <= 0xd7);
    }

    private static boolean isSofMarker(int marker) {
        return marker >= 0xc0 && marker <= 0xcf
                && marker != 0xc4 && marker != 0xc8 && marker != 0xcc;
    }

    private static boolean isProgressiveSof(int marker) {
        return marker == 0xc2 || marker == 0xc6 || marker == 0xca || marker == 0xce;
    }

    private static int readUnsignedByte(InputStream input) throws IOException {
        int value = input.read();
        if (value == -1) {
            throw invalidImage();
        }
        return value;
    }

    private static int readUnsignedShort(InputStream input) throws IOException {
        return (readUnsignedByte(input) << 8) | readUnsignedByte(input);
    }

    private static ApiException invalidImage() {
        return new ApiException(ErrorCode.INVALID_REQUEST, "올바른 JPEG 또는 PNG 사진을 첨부해 주세요.");
    }

    private static int readOrientation(ImageInputStream input, long size, boolean jpeg) throws IOException {
        // 이미지 리더가 헤더 조회에 사용한 위치를 보존한다.
        long position = input.getStreamPosition();
        try {
            return jpeg ? jpegOrientation(input, size) : pngOrientation(input, size);
        } finally {
            input.seek(position);
        }
    }

    private static int jpegOrientation(ImageInputStream input, long size) throws IOException {
        input.seek(2); // SOI
        while (input.getStreamPosition() < size && input.readUnsignedByte() == 0xff) {
            int marker;
            do {
                marker = input.readUnsignedByte();
            } while (marker == 0xff);
            if (marker == 0xda || marker == 0xd9) { // SOS 또는 EOI
                break;
            }
            int length = input.readUnsignedShort() - 2;
            long end = input.getStreamPosition() + length;
            if (length < 0 || end > size) {
                throw invalidImage();
            }
            if (marker == 0xe1 && length >= 6
                    && input.readInt() == 0x45786966 && input.readUnsignedShort() == 0) { // Exif\0\0
                return tiffOrientation(input, length - 6);
            }
            input.seek(end);
        }
        return 1;
    }

    private static int pngOrientation(ImageInputStream input, long size) throws IOException {
        input.seek(33); // PNG 서명과 IHDR 다음
        int orientation = 1;
        while (input.getStreamPosition() + 12 <= size) {
            long length = input.readUnsignedInt();
            int type = input.readInt();
            long end = input.getStreamPosition() + length + 4; // CRC 포함
            if (end > size) {
                throw invalidImage();
            }
            if (type == 0x65584966) { // eXIf
                orientation = tiffOrientation(input, (int) length);
            }
            if (type == 0x49454e44 && length == 0) { // IEND
                return orientation;
            }
            input.seek(end);
        }
        throw invalidImage();
    }

    private static int tiffOrientation(ImageInputStream input, int length) throws IOException {
        if (length < 8) {
            return 1;
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        ByteBuffer tiff = ByteBuffer.wrap(bytes);
        switch (tiff.getShort(0)) {
            case 0x4949 -> tiff.order(ByteOrder.LITTLE_ENDIAN);
            case 0x4d4d -> tiff.order(ByteOrder.BIG_ENDIAN);
            default -> { return 1; }
        }
        int offset = tiff.getInt(4);
        if (tiff.getShort(2) != 42 || offset < 8 || offset > length - 2) {
            return 1;
        }
        int entries = Short.toUnsignedInt(tiff.getShort(offset));
        for (int entry = offset + 2; entries > 0 && entry <= length - 12; entry += 12, entries--) {
            if (tiff.getShort(entry) == 0x0112 && tiff.getShort(entry + 2) == 3 && tiff.getInt(entry + 4) == 1) {
                int orientation = tiff.getShort(entry + 8);
                return orientation >= 1 && orientation <= 8 ? orientation : 1;
            }
        }
        return 1;
    }

    private static BufferedImage toRgb(BufferedImage source, int orientation) {
        int width = source.getWidth();
        int height = source.getHeight();
        int orientedWidth = orientation >= 5 ? height : width;
        int orientedHeight = orientation >= 5 ? width : height;
        double scale = Math.min(1.0, (double) MAX_OUTPUT_SIDE / Math.max(orientedWidth, orientedHeight));
        int targetWidth = Math.max(1, (int) Math.round(orientedWidth * scale));
        int targetHeight = Math.max(1, (int) Math.round(orientedHeight * scale));

        AffineTransform orient = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
            default -> new AffineTransform();
        };
        BufferedImage output = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        var graphics = output.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, targetWidth, targetHeight);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.scale((double) targetWidth / orientedWidth, (double) targetHeight / orientedHeight);
            graphics.drawImage(source, orient, null);
        } finally {
            graphics.dispose();
        }
        return output;
    }
}
