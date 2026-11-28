package com.pdk.job.service.EmailService;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import com.pdk.job.controller.ApiFailure;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;
import static org.assertj.core.api.Assertions.*;

class ResumeValidatorTest {
    private final ResumeValidator validator = new ResumeValidator(DataSize.ofMegabytes(5));

    @Test
    void preservesAnActualPdf() throws Exception {
        byte[] pdf = Files.readAllBytes(Path.of("api-tests/email/synthetic-resume.pdf"));
        assertThat(validator.validate(pdf(pdf))).isEqualTo(pdf);
    }

    @Test
    void rejectsEmptyOversizedAndIncorrectMedia() {
        rejected(pdf(new byte[0]), 400);
        rejected(pdf(new byte[5 * 1024 * 1024 + 1]), 413);
        rejected(new MockMultipartFile("resume", "resume.pdf", "text/plain", new byte[]{1}), 415);
        rejected(pdf("pretending to be PDF".getBytes(StandardCharsets.US_ASCII)), 415);
    }

    @Test
    void rejectsMissingTypeAndUnexpectedEndOfUpload() {
        rejected(new MockMultipartFile("resume", "resume.pdf", null, new byte[]{1}), 415);
        var endedEarly = new MockMultipartFile("resume", "resume.pdf", "application/pdf", new byte[]{1}) {
            @Override
            public InputStream getInputStream() {
                return InputStream.nullInputStream();
            }
        };
        rejected(endedEarly, 400);
    }

    @Test
    void boundedReadRejectsOversizedStreamEvenWithIncorrectReportedLength() {
        var file = new MockMultipartFile("resume", "resume.pdf", "application/pdf", new byte[17]) {
            @Override
            public long getSize() {
                return 1;
            }
        };
        assertThatThrownBy(() -> new ResumeValidator(DataSize.ofBytes(16)).validate(file))
                .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.status()).isEqualTo(413));
    }

    @Test
    void rejectsTruncatedAndMalformedPdf() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("api-tests/email/synthetic-resume.pdf"));
        rejected(pdf(Arrays.copyOf(bytes, bytes.length - 9)), 400);
        rejected(pdf("%PDF-1.7\nstartxref\n12\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)), 400);
    }

    @Test
    void rejectsEncryptedPdfEvenWithEmptyUserPassword() throws Exception {
        for (String password : new String[]{"secret", ""}) {
            try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
                document.addPage(new PDPage());
                document.protect(new StandardProtectionPolicy("owner", password, new AccessPermission()));
                document.save(output);
                rejected(pdf(output.toByteArray()), 400);
            }
        }
    }

    @Test
    void rejectsExcessivePageCounts() throws Exception {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            for (int page = 0; page <= 500; page++) document.addPage(new PDPage());
            document.save(output);
            rejected(pdf(output.toByteArray()), 400);
        }
    }

    private MockMultipartFile pdf(byte[] contents) {
        return new MockMultipartFile("resume", "resume.pdf", "application/pdf", contents);
    }

    private void rejected(MockMultipartFile file, int status) {
        assertThatThrownBy(() -> validator.validate(file))
                .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.status()).isEqualTo(status));
    }
}
