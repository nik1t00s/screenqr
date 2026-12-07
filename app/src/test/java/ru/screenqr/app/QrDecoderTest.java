package ru.screenqr.app;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class QrDecoderTest {
    @Test public void findsQrInsideWebinarFrameAndInvertedFrame() throws Exception {
        String url = "https://example.edu/attendance?qr=synthetic-token";
        BitMatrix qr = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 330, 330);
        for (boolean invert : new boolean[]{false, true}) {
            int[] screen = new int[720 * 1280]; Arrays.fill(screen, invert ? 0xff000000 : 0xffffffff);
            for (int y = 0; y < qr.getHeight(); y++)
                for (int x = 0; x < qr.getWidth(); x++)
                    screen[(y + 400) * 720 + x + 180] = qr.get(x, y) ^ invert ? 0xff000000 : 0xffffffff;
            assertTrue(QrDecoder.decode(720, 1280, screen).contains(url));
        }
    }
    @Test public void emptyScreenDoesNotProduceLink() {
        int[] screen = new int[320 * 480]; Arrays.fill(screen, 0xffffffff);
        assertTrue(QrDecoder.decode(320, 480, screen).isEmpty());
    }
    @Test public void multipleQrCodesAreReturnedForUserChoice() throws Exception {
        int[] screen = new int[900 * 500]; Arrays.fill(screen, 0xffffffff);
        String[] urls = {"https://example.edu/first", "https://example.edu/second"};
        for (int i = 0; i < urls.length; i++) {
            BitMatrix qr = new QRCodeWriter().encode(urls[i], BarcodeFormat.QR_CODE, 300, 300);
            for (int y = 0; y < 300; y++) for (int x = 0; x < 300; x++)
                screen[(y + 100) * 900 + x + 50 + i * 450] = qr.get(x,y) ? 0xff000000 : 0xffffffff;
        }
        assertTrue(QrDecoder.decode(900, 500, screen).containsAll(Arrays.asList(urls)));
    }
}
