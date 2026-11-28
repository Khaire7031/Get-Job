package com.pdk.job.service.EmailService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.io.ScratchFile;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import com.pdk.job.controller.ApiFailure;

@Component
public class ResumeValidator {
    private static final Pattern END = Pattern.compile("startxref\\s+[0-9]{1,8}\\s+%%EOF[\\x00\\t\\n\\f\\r ]*\\z");
    private static final int MAX_OBJECTS = 10_000;
    private static final long PARSER_CACHE_BYTES = 8L * 1024 * 1024;
    private final int limit;

    public ResumeValidator(@Value("${spring.servlet.multipart.max-file-size}") DataSize limit) {
        this.limit = Math.toIntExact(limit.toBytes());
    }

    byte[] validate(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new ApiFailure(400, "empty_resume", "Supply a non-empty PDF resume.");
        }
        if (file.getSize() > limit) {
            throw tooLarge();
        }
        if (file.getContentType() == null
                || !MediaType.APPLICATION_PDF.equalsTypeAndSubtype(MediaType.parseMediaType(file.getContentType()))) {
            throw unsupported();
        }
        byte[] bytes;
        try (var stream = file.getInputStream()) {
            bytes = stream.readNBytes(limit + 1);
        }
        if (bytes.length > limit) {
            throw tooLarge();
        }
        if (bytes.length == 0) {
            throw new ApiFailure(400, "empty_resume", "Supply a non-empty PDF resume.");
        }
        if (!new String(bytes, 0, Math.min(bytes.length, 5), StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw unsupported();
        }
        int tail = Math.max(0, bytes.length - 1024);
        if (!END.matcher(new String(bytes, tail, bytes.length - tail, StandardCharsets.US_ASCII)).find()) {
            throw invalid();
        }
        try (var input = new RandomAccessReadBuffer(bytes);
                var document = new PDFParser(input, "", null, null,
                        () -> ScratchFile.getMainMemoryOnlyInstance(PARSER_CACHE_BYTES)).parse(false)) {
            if (document.isEncrypted() || document.getDocument().getXrefTable().size() > MAX_OBJECTS) {
                throw invalid();
            }
            int pages = document.getNumberOfPages();
            if (pages < 1 || pages > 500) {
                throw invalid();
            }
        } catch (ApiFailure failure) {
            throw failure;
        } catch (IOException | RuntimeException | StackOverflowError e) {
            throw invalid();
        }
        return bytes;
    }

    private ApiFailure tooLarge() {
        return new ApiFailure(413, "upload_too_large", "The PDF exceeds its size limit.");
    }

    private ApiFailure unsupported() {
        return new ApiFailure(415, "unsupported_resume", "The resume must be a PDF.");
    }

    private ApiFailure invalid() {
        return new ApiFailure(400, "invalid_pdf", "Supply a readable, unencrypted PDF resume.");
    }
}
