package com.maxsolch.shop.ai.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxsolch.shop.ai.domain.AiError;
import com.maxsolch.shop.ai.domain.AiFile;
import com.maxsolch.shop.ai.domain.AiFileObjects;
import com.maxsolch.shop.ai.domain.ChatModel.ImagePart;
import com.maxsolch.shop.ai.domain.PicturePart;
import com.maxsolch.shop.ai.domain.PicturePart.Area;
import com.maxsolch.shop.ai.infra.AiFileRepository;
import com.maxsolch.shop.platform.error.DomainException;
import com.maxsolch.shop.platform.jobs.Workers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The strips of a long screenshot: full width, cut from the original and only then brought to the size of the model. */
class AiPicturesTest {

    private final Workers workers = new Workers();
    private final AiImagePrep prep = new AiImagePrep(workers);
    private final AiFileRepository files = mock(AiFileRepository.class);
    private final AiFileObjects objects = mock(AiFileObjects.class);
    private final AiPictures pictures = new AiPictures(files, objects, prep, new ObjectMapper());

    @AfterEach
    void stop() {
        workers.destroy();
    }

    /** White with a red band across the lower half. */
    private static byte[] picture(int w, int h) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setPaint(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setPaint(Color.RED);
        g.fillRect(0, h / 2, w, h - h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private void stored(long id, byte[] bytes) {
        AiFile f = mock(AiFile.class);
        when(f.getId()).thenReturn(id);
        when(f.getObjectKey()).thenReturn("k" + id);
        when(f.getMime()).thenReturn("image/png");
        when(files.findByIdIn(anyCollection())).thenReturn(List.of(f));
        when(objects.get("k" + id)).thenReturn(bytes);
    }

    private static BufferedImage read(ImagePart p) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(p.data()));
    }

    @Test
    void aLongScreenshotKeepsItsWidthWhenItIsStored() throws IOException {
        AiImagePrep.Image longOne = prep.prepare(picture(1000, 6000)).getFirst();
        assertThat(List.of(longOne.width(), longOne.height())).containsExactly(1000, 6000);

        AiImagePrep.Image phone = prep.prepare(picture(1170, 2532)).getFirst();
        assertThat(phone.height()).isEqualTo(AiImagePrep.MAX_SIDE);
    }

    @Test
    void aStripIsCutFromTheOriginalAndFitsTheModel() throws IOException {
        stored(7, picture(1000, 6000));

        List<ImagePart> parts = pictures.cut(List.of(new PicturePart(7, "p7s1", 0, new Area(0, 0, 10_000, 4_000)),
                new PicturePart(7, "p7s2", 0, new Area(0, 6_000, 10_000, 10_000))));

        assertThat(parts).hasSize(2);
        BufferedImage first = read(parts.get(0));
        assertThat(List.of(first.getWidth(), first.getHeight())).containsExactly(667, 1600);
        assertThat(new Color(first.getRGB(300, 1500))).isEqualTo(Color.WHITE);
        assertThat(new Color(read(parts.get(1)).getRGB(300, 100))).isEqualTo(Color.RED);
        assertThat(pictures.sizes(List.of(7L))).isEqualTo(Map.of(7L, new AiPictures.Pixels(1000, 6000)));
    }

    @Test
    void theAreaIsTakenFromTheTurnedPicture() throws IOException {
        stored(7, picture(400, 200));

        // a quarter turn clockwise brings the lower half to the left
        BufferedImage left = read(pictures.cut(List.of(new PicturePart(7, "p7", 1, new Area(0, 0, 5_000, 10_000)))).getFirst());

        assertThat(List.of(left.getWidth(), left.getHeight())).containsExactly(100, 400);
        assertThat(new Color(left.getRGB(50, 200))).isEqualTo(Color.RED);
    }

    @Test
    void aWholeSmallPictureGoesAsItIsAndTheListSurvivesTheDatabase() throws IOException {
        byte[] bytes = picture(100, 100);
        stored(7, bytes);
        List<PicturePart> parts = List.of(new PicturePart(7, "p7", 0, Area.ALL));

        assertThat(pictures.cut(pictures.parts(pictures.json(parts))).getFirst().data()).isSameAs(bytes);
    }

    @Test
    void aMissingPageStopsTheWholeReading() throws IOException {
        stored(7, picture(100, 100));
        List<PicturePart> parts = List.of(new PicturePart(7, "p7", 0, Area.ALL), new PicturePart(8, "p8", 0, Area.ALL));

        assertThatThrownBy(() -> pictures.cut(parts)).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AiError.FILES_GONE));
    }
}
