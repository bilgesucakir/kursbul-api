package com.kursbul.api.controller.image;

import com.kursbul.api.dto.image.ImageOrderRequest;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.service.image.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The photos of a venue (location) (doc 25): up to 8, ordered. Same rights as editing the location: owners and admins. */
@Tag(name = "Venue photos", description = "Photos of a venue (multipart upload, JPEG or PNG, at most 10 MB, at most 8 per venue)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/locations/{locationId}/photos", produces = MediaType.APPLICATION_JSON_VALUE)
public class LocationImageController {

    private static final String MEMBER = "@access.isProviderMember(#providerId) or @access.isAdmin()";

    private final ImageService images;

    public LocationImageController(ImageService images) {
        this.images = images;
    }

    @Operation(summary = "Add a photo at the end (multipart field \"file\"); 409 PHOTO_LIMIT at 8")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public ImageResponse add(@PathVariable UUID providerId, @PathVariable UUID locationId, @RequestPart("file") MultipartFile file) {
        return images.addLocationPhoto(providerId, locationId, file);
    }

    @Operation(summary = "Delete a photo")
    @DeleteMapping("/{imageId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID locationId, @PathVariable UUID imageId) {
        images.deleteLocationPhoto(providerId, locationId, imageId);
    }

    @Operation(summary = "Set the order: every photo id exactly once (400 INVALID_IMAGE_ORDER otherwise)")
    @PutMapping(path = "/order", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public List<ImageResponse> reorder(@PathVariable UUID providerId, @PathVariable UUID locationId, @Valid @RequestBody ImageOrderRequest request) {
        return images.reorderLocationPhotos(providerId, locationId, request);
    }
}
