package ru.screenqr.app;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class QrDecoder {
    private QrDecoder() {}
    public static List<String> decode(int width, int height, int[] pixels) {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, true);
        LinkedHashSet<String> values = new LinkedHashSet<>();
        RGBLuminanceSource source = new RGBLuminanceSource(width, height, pixels);
        for (boolean inverted : new boolean[]{false, true}) {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(inverted ? source.invert() : source));
            try {
                Result[] results = new QRCodeMultiReader().decodeMultiple(bitmap, hints);
                for (Result result : results) values.add(result.getText());
            } catch (com.google.zxing.NotFoundException ignored) { }
        }
        return new ArrayList<>(values);
    }
}
