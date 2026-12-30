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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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

    private static MultipartFile trackingFile(byte[] bytes, Runnable onDecode) {
        return new MockMultipartFile("images", "photo.png", "image/png", bytes) {
            @Override
            public InputStream getInputStream() throws IOException {
                onDecode.run();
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
