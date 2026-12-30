package com.study.yagoomap.domain.place.controller;

import com.study.yagoomap.domain.place.dto.RejectReportRequest;
import com.study.yagoomap.domain.place.dto.ReportRequest;
import com.study.yagoomap.domain.place.service.PlaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:yagoomap-report-images-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
class ReportImagesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicInteger CLIENT_ID = new AtomicInteger();
    private static final String REPORT = """
            {"placeName":"사진 제보 장소","address":"서울 마포구 월드컵로 100","teamId":1,
             "team":"LG 트윈스","content":"야구 중계","referenceLink":"https://example.org"}
            """;

    @TempDir
    static Path imageDirectory;

    @DynamicPropertySource
    static void imageSettings(DynamicPropertyRegistry registry) {
        registry.add("yagoomap.images.directory", () -> imageDirectory.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlaceService placeService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String clientIp;

    @BeforeEach
    void useSeparateRateLimitWindow() {
        clientIp = "192.0.2." + CLIENT_ID.incrementAndGet();
    }

    @Test
    void keepsImagesPrivateUntilApprovalAndHidesThemAgainAfterDeactivation() throws Exception {
        long reportId = json(submit(REPORT, image("camera-location.jpeg", "image/jpeg", jpegWithGpsAndOrientation()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.photos").doesNotExist())).get("id").asLong();
        String adminPhoto = adminPhoto(reportId);
        String fileName = fileName(adminPhoto);
        assertThat(fileName).matches("[0-9a-f-]{36}\\.jpg");
        assertThat(imageDirectory.resolve(fileName)).exists();

        mockMvc.perform(get(adminPhoto)).andExpect(status().isUnauthorized());
        byte[] stored = mockMvc.perform(get(adminPhoto).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(stored));
        assertThat(decoded.getWidth()).isEqualTo(1067);
        assertThat(decoded.getHeight()).isEqualTo(1600);
        assertThat(new Color(decoded.getRGB(500, 200)).getRed()).isGreaterThan(230);
        assertThat(new Color(decoded.getRGB(500, 1400)).getBlue()).isGreaterThan(230);

        long unrelatedPlaceId = json(mockMvc.perform(get("/api/places")).andExpect(status().isOk())).get(0).get("id").asLong();
        String unrelatedPhoto = "/api/places/" + unrelatedPlaceId + "/photos/" + fileName;
        mockMvc.perform(get(unrelatedPhoto)).andExpect(status().isNotFound());

        long placeId = json(adminPost(reportId, "approve", """
                {"latitude":37.565,"longitude":126.895}
                """).andExpect(status().isOk())).get("id").asLong();
        String publicPhoto = "/api/places/" + placeId + "/photos/" + fileName;
        mockMvc.perform(get("/api/places/{id}", placeId))
                .andExpect(jsonPath("$.photos[0]").value(publicPhoto));
        mockMvc.perform(get("/api/places")).andExpect(jsonPath("$[*].photos").isEmpty());
        mockMvc.perform(get(publicPhoto))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(stored));
        mockMvc.perform(get(unrelatedPhoto)).andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/places/{id}", placeId).with(admin())).andExpect(status().isOk());
        mockMvc.perform(get(publicPhoto)).andExpect(status().isNotFound());
        mockMvc.perform(get(adminPhoto).with(admin())).andExpect(status().isOk());
    }

    @Test
    void deletesRejectedPhotosOnlyAfterCommit() throws Exception {
        long reportId = json(submit(REPORT, image("not-a-png.txt", "text/plain", png()))
                .andExpect(status().isOk())).get("id").asLong();
        String adminPhoto = adminPhoto(reportId);
        Path storedFile = imageDirectory.resolve(fileName(adminPhoto));
        var transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            placeService.rejectReport(reportId, new RejectReportRequest("중복"));
            assertThat(storedFile).exists();
            status.setRollbackOnly();
        });
        assertThat(storedFile).exists();
        mockMvc.perform(get(adminPhoto).with(admin())).andExpect(status().isOk());

        transaction.executeWithoutResult(status -> {
            placeService.rejectReport(reportId, new RejectReportRequest("중복"));
            assertThat(storedFile).exists();
        });
        assertThat(storedFile).doesNotExist();
        mockMvc.perform(get(adminPhoto).with(admin())).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/reports/{id}", reportId).with(admin()))
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.photos").doesNotExist());
    }

    @Test
    void stillRejectsWhenPhotoDeletionFails() throws Exception {
        long reportId = json(submit(REPORT, image("photo.png", "image/png", png()))
                .andExpect(status().isOk())).get("id").asLong();
        String adminPhoto = adminPhoto(reportId);
        Path storedFile = imageDirectory.resolve(fileName(adminPhoto));
        Files.delete(storedFile);
        Files.createDirectory(storedFile);
        Files.createFile(storedFile.resolve("occupied"));

        adminPost(reportId, "reject", "{\"reason\":\"중복\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        mockMvc.perform(get(adminPhoto).with(admin())).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidImagesAndRollsBackFilesInTheSameUpload() throws Exception {
        List<Path> before = storedFiles();
        var fakeJpeg = image("fake.jpg", "image/jpeg", new byte[]{1, 2, 3});
        submit(REPORT, image("valid.png", "image/png", png()), fakeJpeg)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));
        byte[] truncated = java.util.Arrays.copyOf(jpegWithGpsAndOrientation(), 400);
        submit(REPORT, image("truncated.jpg", "image/jpeg", truncated))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));
        assertThat(storedFiles()).containsExactlyElementsOf(before);
    }

    @Test
    void rejectsTooManyImagesOversizedFileAndOversizedDimensions() throws Exception {
        var png = image("photo.png", "image/png", png());
        submit(REPORT, png, png, png, png)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));
        submit(REPORT, image("big.png", "image/png", new byte[5 * 1024 * 1024 + 1]))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("COMMON_413_001"));
        // 헤더만 있고 픽셀 데이터가 없는 PNG도 디코딩 오류보다 치수 제한을 먼저 반환한다.
        submit(REPORT, image("pixels.png", "image/png", pngHeader(10_000, 10_000)))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("COMMON_413_001"));
    }

    @Test
    void cleansUpAllImagesWhenTheDatabaseWriteFails() throws Exception {
        List<Path> before = storedFiles();
        var invalidReport = new ReportRequest("장".repeat(256), "서울 마포구", 1, "LG 트윈스", "", "");
        var png = image("photo.png", "image/png", png());

        assertThatThrownBy(() -> placeService.createReport(invalidReport, List.of(png, png)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(storedFiles()).containsExactlyElementsOf(before);
    }

    @Test
    void decodesImagesOutsideAnActiveTransaction() throws Exception {
        var transactionActiveDuringDecode = new AtomicBoolean(true);
        MultipartFile image = new MockMultipartFile("images", "photo.png", "image/png", png()) {
            @Override
            public InputStream getInputStream() throws IOException {
                transactionActiveDuringDecode.set(TransactionSynchronizationManager.isActualTransactionActive());
                return super.getInputStream();
            }
        };

        var report = new TransactionTemplate(transactionManager).execute(status -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return placeService.createReport(
                    new ReportRequest("트랜잭션 분리 제보", "서울 마포구 월드컵로 100", 1, "LG 트윈스", "중계", ""),
                    List.of(image)
            );
        });

        assertThat(transactionActiveDuringDecode).isFalse();
        assertThat(report.status()).isEqualTo("PENDING");
        mockMvc.perform(get(adminPhoto(report.id())).with(admin())).andExpect(status().isOk());
    }

    @Test
    void sharesValidationAndRateLimitWithJsonSubmissions() throws Exception {
        mockMvc.perform(post("/api/reports").with(client()).contentType(MediaType.APPLICATION_JSON).content(REPORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.placeName").value("사진 제보 장소"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.photos").doesNotExist());
        submit(REPORT).andExpect(status().isOk());
        submit(REPORT.replace("사진 제보 장소", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").isNotEmpty());
        submit(REPORT).andExpect(status().isOk());
        submit(REPORT).andExpect(status().isOk());
        submit(REPORT)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("COMMON_429_001"));
    }

    private ResultActions submit(String report, MockMultipartFile... images) throws Exception {
        var request = multipart("/api/reports").file(
                new MockMultipartFile("report", "", "application/json", report.getBytes(StandardCharsets.UTF_8)));
        for (MockMultipartFile image : images) {
            request.file(image);
        }
        return mockMvc.perform(request.with(client()));
    }

    private RequestPostProcessor client() {
        return request -> {
            request.setRemoteAddr(clientIp);
            return request;
        };
    }

    private RequestPostProcessor admin() {
        return httpBasic("admin", "test-password");
    }

    private ResultActions adminPost(long reportId, String action, String payload) throws Exception {
        return mockMvc.perform(post("/api/admin/reports/{id}/{action}", reportId, action)
                .with(admin()).contentType(MediaType.APPLICATION_JSON).content(payload));
    }

    private String adminPhoto(long reportId) throws Exception {
        JsonNode reports = json(mockMvc.perform(get("/api/admin/reports").param("status", "PENDING").with(admin()))
                .andExpect(status().isOk()));
        for (JsonNode report : reports) {
            if (report.get("id").asLong() == reportId) {
                return report.get("photos").get(0).asString();
            }
        }
        throw new AssertionError("관리자 목록에 제보가 없습니다.");
    }

    private static String fileName(String photoUrl) {
        return photoUrl.substring(photoUrl.lastIndexOf('/') + 1);
    }

    private static List<Path> storedFiles() throws IOException {
        try (var paths = Files.list(imageDirectory)) {
            return paths.sorted().toList();
        }
    }

    private static JsonNode json(ResultActions response) throws Exception {
        return JSON.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private static MockMultipartFile image(String fileName, String mediaType, byte[] bytes) {
        return new MockMultipartFile("images", fileName, mediaType, bytes);
    }

    private static byte[] png() throws IOException {
        var image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", output);
        return output.toByteArray();
    }

    private static byte[] pngHeader(int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var png = new DataOutputStream(output)) {
            png.writeLong(0x89504e470d0a1a0aL);
            png.writeInt(13);
            byte[] header = ByteBuffer.allocate(17).putInt(0x49484452)
                    .putInt(width).putInt(height).put(new byte[]{8, 2, 0, 0, 0}).array();
            var crc = new CRC32();
            crc.update(header);
            png.write(header);
            png.writeInt((int) crc.getValue());
        }
        return output.toByteArray();
    }

    private static byte[] jpegWithGpsAndOrientation() throws IOException {
        var image = new BufferedImage(1800, 1200, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, 900, 1200);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(900, 0, 900, 1200);
        } finally {
            graphics.dispose();
        }

        // TIFF IFD0의 방향(90도 시계 방향)과 GPS IFD의 위도·경도.
        ByteBuffer tiff = ByteBuffer.allocate(152);
        tiff.putShort((short) 0x4d4d).putShort((short) 42).putInt(8).putShort((short) 2);
        tiffEntry(tiff, 0x0112, 3, 1, 6 << 16);
        tiffEntry(tiff, 0x8825, 4, 1, 38);
        tiff.putInt(0).putShort((short) 5);
        tiffEntry(tiff, 0, 1, 4, 0x02030000);
        tiffEntry(tiff, 1, 2, 2, 'N' << 24);
        tiffEntry(tiff, 2, 5, 3, 104);
        tiffEntry(tiff, 3, 2, 2, 'E' << 24);
        tiffEntry(tiff, 4, 5, 3, 128);
        tiff.putInt(0);
        for (int coordinate : new int[]{37, 33, 0, 126, 58, 0}) {
            tiff.putInt(coordinate).putInt(1);
        }

        var encoded = new ByteArrayOutputStream();
        ImageIO.write(image, "JPEG", encoded);
        byte[] jpeg = encoded.toByteArray();
        var output = new ByteArrayOutputStream();
        try (var exif = new DataOutputStream(output)) {
            exif.write(jpeg, 0, 2);
            exif.writeShort(0xffe1);
            exif.writeShort(2 + 6 + tiff.capacity());
            exif.write(new byte[]{'E', 'x', 'i', 'f', 0, 0});
            exif.write(tiff.array());
            exif.write(jpeg, 2, jpeg.length - 2);
        }
        return output.toByteArray();
    }

    private static void tiffEntry(ByteBuffer tiff, int tag, int type, int count, int value) {
        tiff.putShort((short) tag).putShort((short) type).putInt(count).putInt(value);
    }
}
