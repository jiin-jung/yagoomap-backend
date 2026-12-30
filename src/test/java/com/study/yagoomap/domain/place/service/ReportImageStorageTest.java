package com.study.yagoomap.domain.place.service;

import com.study.yagoomap.domain.place.controller.PlaceController;
import com.study.yagoomap.domain.place.dto.ReportRequest;
import com.study.yagoomap.domain.place.entity.ReportEntity;
import com.study.yagoomap.domain.place.repository.ReportRepository;
import com.study.yagoomap.global.error.ApiException;
import com.study.yagoomap.global.error.ErrorCode;
import com.study.yagoomap.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReportImageStorageTest {

    private static final ReportRequest REPORT = new ReportRequest(
            "동시 처리 제보", "서울 마포구 월드컵로 100", 1L, "LG 트윈스", "중계", ""
    );
    private static final String REPORT_JSON = """
            {"placeName":"동시 처리 제보","address":"서울 마포구 월드컵로 100","teamId":1,
             "team":"LG 트윈스","content":"중계","referenceLink":""}
            """;

    @TempDir
    Path imageDirectory;

    @Test
    void serializesImageDecodingAcrossConcurrentRequests() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofSeconds(2));
        var active = new AtomicInteger();
        var maxActive = new AtomicInteger();
        var firstEntered = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        byte[] png = png();

        MultipartFile first = trackingFile(png, () -> {
            recordConcurrency(active, maxActive);
            firstEntered.countDown();
            await(releaseFirst);
            active.decrementAndGet();
        });
        MultipartFile second = trackingFile(png, () -> {
            recordConcurrency(active, maxActive);
            active.decrementAndGet();
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<String> firstFuture = executor.submit(() -> storage.store(first));
            assertThat(firstEntered.await(2, TimeUnit.SECONDS)).isTrue();

            Future<String> secondFuture = executor.submit(() -> storage.store(second));
            Thread.sleep(50);
            assertThat(secondFuture.isDone()).isFalse();

            releaseFirst.countDown();
            assertThat(imageDirectory.resolve(firstFuture.get(2, TimeUnit.SECONDS))).exists();
            assertThat(imageDirectory.resolve(secondFuture.get(2, TimeUnit.SECONDS))).exists();
        }
        assertThat(maxActive.get()).isEqualTo(1);
    }

    @Test
    void returnsTooManyRequestsWhenDecodeWaitTimesOutAndRecoversAfterRelease() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofMillis(100));
        var reportRepository = savingReportRepository();
        var placeService = placeService(storage, reportRepository, new StubTransactionManager(false));
        var mockMvc = MockMvcBuilders.standaloneSetup(new PlaceController(placeService, null))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        byte[] png = png();
        MultipartFile blocking = trackingFile(png, () -> {
            entered.countDown();
            await(release);
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<String> active = executor.submit(() -> storage.store(blocking));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

            try {
                mockMvc.perform(multipart("/api/reports")
                                .file(new MockMultipartFile("report", "", "application/json",
                                        REPORT_JSON.getBytes(StandardCharsets.UTF_8)))
                                .file(new MockMultipartFile("images", "photo.png", "image/png", png)))
                        .andExpect(status().isTooManyRequests())
                        .andExpect(jsonPath("$.code").value("COMMON_429_001"));
            } finally {
                release.countDown();
            }
            assertThat(imageDirectory.resolve(active.get(2, TimeUnit.SECONDS))).exists();
        }

        mockMvc.perform(multipart("/api/reports")
                        .file(new MockMultipartFile("report", "", "application/json",
                                REPORT_JSON.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("images", "photo.png", "image/png", png)))
                .andExpect(status().isOk());
    }

    @Test
    void cleansUpAlreadyStoredImagesWhenSubsequentImageTimesOut() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofMillis(100));
        var reportRepository = mock(ReportRepository.class);
        var placeService = placeService(storage, reportRepository, new StubTransactionManager(false));
        var blockerEntered = new CountDownLatch(1);
        var releaseBlocker = new CountDownLatch(1);
        byte[] png = png();

        try (var executor = Executors.newSingleThreadExecutor()) {
            MultipartFile blocker = trackingFile(png, () -> {
                blockerEntered.countDown();
                await(releaseBlocker);
            });
            var blockerStarted = new AtomicBoolean();
            MultipartFile first = new MockMultipartFile("images", "first.png", "image/png", png);
            MultipartFile second = new MockMultipartFile("images", "second.png", "image/png", png) {
                @Override
                public long getSize() {
                    if (blockerStarted.compareAndSet(false, true)) {
                        executor.submit(() -> storage.store(blocker));
                        await(blockerEntered);
                    }
                    return super.getSize();
                }
            };

            try {
                assertThatThrownBy(() -> placeService.createReport(REPORT, List.of(first, second)))
                        .isInstanceOfSatisfying(ApiException.class,
                                error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS));
                assertThat(storedFiles()).isEmpty();
            } finally {
                releaseBlocker.countDown();
            }
        }
    }

    @Test
    void cleansUpStoredFilesWhenTransactionCannotStart() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofSeconds(1));
        var reportRepository = mock(ReportRepository.class);
        var failingTxManager = mock(PlatformTransactionManager.class);
        when(failingTxManager.getTransaction(any())).thenThrow(new CannotCreateTransactionException("DB 연결 실패"));
        var placeService = placeService(storage, reportRepository, failingTxManager);
        var png = new MockMultipartFile("images", "photo.png", "image/png", png());

        assertThatThrownBy(() -> placeService.createReport(REPORT, List.of(png)))
                .isInstanceOf(CannotCreateTransactionException.class);
        assertThat(storedFiles()).isEmpty();
    }

    @Test
    void keepsStoredFilesWhenCommitOutcomeIsUnknown() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofSeconds(1));
        var reportRepository = savingReportRepository();
        var placeService = placeService(storage, reportRepository, new StubTransactionManager(true));
        var png = new MockMultipartFile("images", "photo.png", "image/png", png());

        assertThatThrownBy(() -> placeService.createReport(REPORT, List.of(png)))
                .isInstanceOf(TransactionSystemException.class);
        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    void rejectsJpegWithTooManyScansBeforeAcquiringPermit() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofMillis(100));
        var excessiveBaselineScans = new MockMultipartFile(
                "images", "scans.jpg", "image/jpeg", syntheticJpeg(0xc0, 64, 32, 3, 31)
        );
        var excessiveProgressiveScans = new MockMultipartFile(
                "images", "progressive-scans.jpg", "image/jpeg", syntheticJpeg(0xc2, 64, 32, 3, 31)
        );

        whilePermitIsHeld(storage, () -> {
            assertThatThrownBy(() -> storage.store(excessiveBaselineScans))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
            assertThatThrownBy(() -> storage.store(excessiveProgressiveScans))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        });
    }

    @Test
    void rejectsLargeProgressiveJpegBeforeAcquiringPermit() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofMillis(100));
        List<MockMultipartFile> largeProgressives = List.of(
                new MockMultipartFile("images", "sof2.jpg", "image/jpeg", syntheticJpeg(0xc2, 4_001, 3_000, 3, 1)),
                new MockMultipartFile("images", "sof6.jpg", "image/jpeg", syntheticJpeg(0xc6, 4_001, 3_000, 3, 1)),
                new MockMultipartFile("images", "sof10.jpg", "image/jpeg", syntheticJpeg(0xca, 4_001, 3_000, 3, 1)),
                new MockMultipartFile("images", "sof14.jpg", "image/jpeg", syntheticJpeg(0xce, 4_001, 3_000, 3, 1))
        );

        whilePermitIsHeld(storage, () -> {
            for (var largeProgressive : largeProgressives) {
                assertThatThrownBy(() -> storage.store(largeProgressive))
                        .isInstanceOfSatisfying(ApiException.class, error -> {
                            assertThat(error.errorCode()).isEqualTo(ErrorCode.CONTENT_TOO_LARGE);
                            assertThat(error.getMessage()).contains("1,200만");
                        });
            }
        });
    }

    @Test
    void rejectsJpegWithUnsupportedComponentCount() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofSeconds(1));
        var fourChannel = new MockMultipartFile(
                "images", "cmyk.jpg", "image/jpeg", syntheticJpeg(0xc0, 64, 32, 4, 1)
        );
        var twoChannel = new MockMultipartFile(
                "images", "two-channel.jpg", "image/jpeg", syntheticJpeg(0xc0, 64, 32, 2, 1)
        );

        assertThatThrownBy(() -> storage.store(fourChannel))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThatThrownBy(() -> storage.store(twoChannel))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
    }

    @Test
    void allowsNormalProgressiveExifThumbnailAndBaseline40MegapixelJpeg() throws Exception {
        var storage = new ReportImageStorage(imageDirectory.toString(), Duration.ofSeconds(1));

        byte[] progressive = progressiveJpeg(320, 240);
        assertThat(containsMarker(progressive, 0xc2)).isTrue();
        assertThat(countMarker(progressive, 0xda)).isGreaterThan(1);
        String progressiveFile = storage.store(
                new MockMultipartFile("images", "web.jpg", "image/jpeg", progressive));
        BufferedImage storedProgressive = ImageIO.read(new ByteArrayInputStream(storage.read(progressiveFile)));
        assertThat(storedProgressive.getWidth()).isEqualTo(320);
        assertThat(storedProgressive.getHeight()).isEqualTo(240);

        byte[] exifWithThumbnail = jpegWithExifThumbnail(160, 120);
        String exifFile = storage.store(
                new MockMultipartFile("images", "camera.jpg", "image/jpeg", exifWithThumbnail));
        BufferedImage storedExif = ImageIO.read(new ByteArrayInputStream(storage.read(exifFile)));
        assertThat(storedExif.getWidth()).isEqualTo(160);
        assertThat(storedExif.getHeight()).isEqualTo(120);

        var baseline40Mp = new MockMultipartFile(
                "images", "baseline-40mp.jpg", "image/jpeg", syntheticJpeg(0xc0, 8_000, 5_000, 3, 1)
        );
        ReportImageStorage.validateJpeg(baseline40Mp);
    }

    private ReportRepository savingReportRepository() {
        var reportRepository = mock(ReportRepository.class);
        when(reportRepository.save(any(ReportEntity.class))).thenAnswer(invocation -> {
            ReportEntity entity = invocation.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", 1L);
            return entity;
        });
        return reportRepository;
    }

    private PlaceService placeService(
            ReportImageStorage storage,
            ReportRepository reportRepository,
            PlatformTransactionManager transactionManager
    ) {
        return new PlaceService(null, reportRepository, null, null, null, transactionManager, storage);
    }

    private List<Path> storedFiles() throws IOException {
        if (!Files.exists(imageDirectory)) {
            return List.of();
        }
        try (var paths = Files.list(imageDirectory)) {
            return paths.sorted().toList();
        }
    }

    private static void recordConcurrency(AtomicInteger active, AtomicInteger maxActive) {
        int current = active.incrementAndGet();
        maxActive.accumulateAndGet(current, Math::max);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("래치 대기 시간이 초과되었습니다.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private void whilePermitIsHeld(ReportImageStorage storage, Runnable action) throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        MultipartFile blocking = trackingFile(png(), () -> {
            entered.countDown();
            await(release);
        });

        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<String> active = executor.submit(() -> storage.store(blocking));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            try {
                action.run();
            } finally {
                release.countDown();
            }
            assertThat(imageDirectory.resolve(active.get(2, TimeUnit.SECONDS))).exists();
        }
    }

    private static MultipartFile trackingFile(byte[] bytes, Runnable onDecode) {
        var calls = new AtomicInteger();
        return new MockMultipartFile("images", "photo.png", "image/png", bytes) {
            @Override
            public InputStream getInputStream() throws IOException {
                if (calls.incrementAndGet() == 2) {
                    onDecode.run();
                }
                return super.getInputStream();
            }
        };
    }

    private static byte[] png() throws IOException {
        var image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", output);
        return output.toByteArray();
    }

    private static byte[] progressiveJpeg(int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, width / 2, height);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(width / 2, 0, width - width / 2, height);
        } finally {
            graphics.dispose();
        }

        var output = new ByteArrayOutputStream();
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var imageOutput = ImageIO.createImageOutputStream(output)) {
            writer.setOutput(imageOutput);
            var params = writer.getDefaultWriteParam();
            params.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new IIOImage(image, null, null), params);
        } finally {
            writer.dispose();
        }
        return output.toByteArray();
    }

    private static byte[] jpegWithExifThumbnail(int width, int height) throws IOException {
        byte[] mainJpeg = baselineJpeg(width, height);
        byte[] thumbnail = baselineJpeg(32, 24);
        var output = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(output)) {
            data.write(mainJpeg, 0, 2); // SOI
            data.writeShort(0xffe1); // APP1
            data.writeShort(2 + 6 + thumbnail.length);
            data.write(new byte[]{'E', 'x', 'i', 'f', 0, 0});
            data.write(thumbnail);
            data.write(mainJpeg, 2, mainJpeg.length - 2);
        }
        return output.toByteArray();
    }

    private static byte[] baselineJpeg(int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "JPEG", output);
        return output.toByteArray();
    }

    private static byte[] syntheticJpeg(int sofMarker, int width, int height, int components, int scans)
            throws IOException {
        var output = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(output)) {
            data.writeShort(0xffd8); // SOI
            data.writeByte(0xff);
            data.writeByte(sofMarker);
            data.writeShort(8 + components * 3);
            data.writeByte(8); // precision
            data.writeShort(height);
            data.writeShort(width);
            data.writeByte(components);
            for (int component = 1; component <= components; component++) {
                data.writeByte(component);
                data.writeByte(0x11);
                data.writeByte(0);
            }
            for (int scan = 0; scan < scans; scan++) {
                data.writeShort(0xffda); // SOS
                data.writeShort(6 + 2);
                data.writeByte(1); // 1 component in scan
                data.writeByte(1);
                data.writeByte(0);
                data.writeByte(0);
                data.writeByte(63);
                data.writeByte(0);
                data.writeByte(0x00); // 최소 엔트로피 데이터
            }
            data.writeShort(0xffd9); // EOI
        }
        return output.toByteArray();
    }

    private static boolean containsMarker(byte[] bytes, int marker) {
        return countMarker(bytes, marker) > 0;
    }

    private static int countMarker(byte[] bytes, int marker) {
        int count = 0;
        for (int index = 0; index < bytes.length - 1; index++) {
            if ((bytes[index] & 0xff) == 0xff && (bytes[index + 1] & 0xff) == marker) {
                count++;
            }
        }
        return count;
    }

    private static final class StubTransactionManager extends AbstractPlatformTransactionManager {

        private final boolean failCommitWithUnknownOutcome;

        private StubTransactionManager(boolean failCommitWithUnknownOutcome) {
            this.failCommitWithUnknownOutcome = failCommitWithUnknownOutcome;
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) throws TransactionException {
            if (failCommitWithUnknownOutcome) {
                throw new TransactionSystemException("커밋 결과를 알 수 없습니다.");
            }
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
