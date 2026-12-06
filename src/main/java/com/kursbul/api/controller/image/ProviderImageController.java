package com.kursbul.api.controller.image;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.service.image.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The logo and the cover photo of a provider (doc 25). Same rights as editing the provider: owners and admins. */
@Tag(name = "Provider pictures", description = "Logo and cover photo (multipart upload, JPEG or PNG, at most 10 MB)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderImageController {

    private static final String MEMBER = "@access.isProviderMember(#providerId) or @access.isAdmin()";

    private final ImageService images;

    public ProviderImageController(ImageService images) {
        this.images = images;
    }

    @Operation(summary = "Upload or replace the logo (owner). Multipart field \"file\"; JPEG or PNG by content, at most 10 MB. A PNG with transparency keeps it")
    @PutMapping(path = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(MEMBER)
    public ImageResponse putLogo(@PathVariable UUID providerId, @RequestPart("file") MultipartFile file) {
        return images.setProviderImage(providerId, ImageKind.PROVIDER_LOGO, file);
    }

    @Operation(summary = "Remove the logo (owner); 404 IMAGE_NOT_FOUND when there is none")
    @DeleteMapping("/logo")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLogo(@PathVariable UUID providerId) {
        images.deleteProviderImage(providerId, ImageKind.PROVIDER_LOGO);
    }

    @Operation(summary = "Upload or replace the cover photo (owner). Same rules as the logo, but always saved as JPEG")
    @PutMapping(path = "/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(MEMBER)
    public ImageResponse putCover(@PathVariable UUID providerId, @RequestPart("file") MultipartFile file) {
        return images.setProviderImage(providerId, ImageKind.PROVIDER_COVER, file);
    }

    @Operation(summary = "Remove the cover photo (owner); 404 IMAGE_NOT_FOUND when there is none")
    @DeleteMapping("/cover")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCover(@PathVariable UUID providerId) {
        images.deleteProviderImage(providerId, ImageKind.PROVIDER_COVER);
    }
}
