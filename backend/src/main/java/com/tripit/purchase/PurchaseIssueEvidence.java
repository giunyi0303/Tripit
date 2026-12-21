package com.tripit.purchase;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.tripit.purchase.PurchaseIssueEvidenceMapper.Image;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PurchaseIssueEvidence {
    private static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 5L * 1024 * 1024;
    private static final int MAX_IMAGES = 5;
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};

    private final PurchaseIssueEvidenceMapper mapper;
    private final PurchaseTransferMapper transfers;

    List<Image> readUploads(List<MultipartFile> files) throws IOException {
        if (files == null) return List.of();
        if (files.size() > MAX_IMAGES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "증빙 이미지는 최대 5장까지 첨부할 수 있어요.");
        }
        if (files.stream().anyMatch(file -> file.getSize() > MAX_IMAGE_BYTES)
                || files.stream().mapToLong(MultipartFile::getSize).sum() > MAX_TOTAL_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "증빙은 한 장당 2MB, 전체 5MB까지 첨부할 수 있어요.");
        }
        List<Image> images = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            byte[] contents = file.getBytes();
            String mediaType = file.getContentType();
            boolean jpeg = MediaType.IMAGE_JPEG_VALUE.equals(mediaType) && hasHeader(contents, JPEG);
            boolean png = MediaType.IMAGE_PNG_VALUE.equals(mediaType) && hasHeader(contents, PNG);
            if (!jpeg && !png) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "증빙 이미지는 JPG 또는 PNG만 첨부할 수 있어요.");
            }
            images.add(new Image(mediaType, contents));
        }
        return images;
    }

    private boolean hasHeader(byte[] contents, byte[] header) {
        return contents.length > header.length
                && Arrays.equals(contents, 0, header.length, header, 0, header.length);
    }

    List<PurchaseIssueEvidenceMapper.EvidenceItem> list(long requestId) {
        if (transfers.findIssueModeration(requestId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return mapper.findItems(requestId);
    }

    ResponseEntity<byte[]> image(long requestId, long evidenceId) {
        Image image = mapper.findImage(requestId, evidenceId);
        if (image == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(image.mediaType()))
                .body(image.contents());
    }
}
