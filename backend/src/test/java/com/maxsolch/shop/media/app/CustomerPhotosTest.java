package com.maxsolch.shop.media.app;

import com.maxsolch.shop.media.domain.FakeImgproxy;
import com.maxsolch.shop.media.domain.InMemoryObjectStore;
import com.maxsolch.shop.media.domain.MediaError;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.web.UploadedFile;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.awt.Color;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** A customer's public photo: only the re-encoded copy is kept, never the file they sent (it carries the GPS place). */
class CustomerPhotosTest {

    private final InMemoryObjectStore store = new InMemoryObjectStore();

    private CustomerPhotos photos(boolean imgproxyUp) {
        return new CustomerPhotos(new UploadValidator(mock(com.maxsolch.shop.platform.i18n.Messages.class)), store,
                new FakeImgproxy(imgproxyUp));
    }

    private static UploadedFile file(byte[] body) {
        return UploadedFile.of(new MockMultipartFile("file", "IMG_1.png", "image/png", body));
    }

    private static void failsWith(MediaError error, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(error));
    }

    @Test
    void keepsOnlyTheReencodedCopy() throws IOException {
        String key = photos(true).storeForReview(file(ImageImportTest.png(40, 30, Color.WHITE, Color.RED)));

        assertThat(key).startsWith("products/reviews/").endsWith("/photo.webp");
        assertThat(store.keys()).containsExactly(key);
    }

    @Test
    void aFailedRenderLeavesNothingBehind() throws IOException {
        byte[] png = ImageImportTest.png(40, 30, Color.WHITE, Color.RED);
        failsWith(MediaError.IMAGE_PROCESSING_FAILED, () -> photos(false).storeForReview(file(png)));
        assertThat(store.keys()).isEmpty();
    }

    @Test
    void refusesWhatIsNotAPictureAndWhatImgproxyWouldRefuse() {
        failsWith(MediaError.BAD_FILE_TYPE, () -> photos(true).storeForReview(file("<html>hello there</html>".getBytes())));
        byte[] huge = new byte[24];
        System.arraycopy(new byte[]{(byte) 0x89, 'P', 'N', 'G'}, 0, huge, 0, 4);
        huge[18] = 0x20; // 8192 px
        huge[22] = 0x20;
        failsWith(MediaError.IMAGE_TOO_LARGE, () -> photos(true).storeForReview(file(huge)));
        assertThat(store.keys()).isEmpty();
    }
}
