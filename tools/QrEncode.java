// Writes text as a QR code PNG, to show on the laptop screen for a phone to scan. Dev tool.
// Run: java -cp <zxing core jar> tools/QrEncode.java "<text>" out.png
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;
import javax.imageio.ImageIO;

public class QrEncode {
  public static void main(String[] args) throws Exception {
    var m = new QRCodeWriter().encode(args[0], BarcodeFormat.QR_CODE, 700, 700, Map.of(EncodeHintType.MARGIN, 2));
    var img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < m.getWidth(); x++) for (int y = 0; y < m.getHeight(); y++) img.setRGB(x, y, m.get(x, y) ? 0 : 0xFFFFFF);
    ImageIO.write(img, "png", new File(args[1]));
  }
}
