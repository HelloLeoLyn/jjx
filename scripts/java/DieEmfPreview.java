import org.apache.poi.hemf.usermodel.HemfPicture;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Locale;

/** Deterministic EMF rasterisation; preserves source files and never changes business data. */
public class DieEmfPreview {
    public static void main(String[] args) throws Exception {
        if(args.length!=2 || args[0].equals("--help")) {
            System.out.println("Usage: DieEmfPreview <input-directory> <output-directory>\nWrites PNG previews only; keeps EMF originals. Requires poi-scratchpad matching repository POI version. No database or service operations.");return;
        }
        Path source=Path.of(args[0]),output=Path.of(args[1]);Files.createDirectories(output);int count=0;
        try(var files=Files.list(source)) {
            for(Path file:files.sorted().toList()) {
                if(!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".emf"))continue;
                try(var input=Files.newInputStream(file)) {
                    var picture=new HemfPicture(input);var bounds=picture.getBounds();
                    if(bounds.getWidth()<=0||bounds.getHeight()<=0)throw new IllegalArgumentException("Empty EMF bounds: "+file);
                    double scale=Math.min(4.0,4096.0/Math.max(bounds.getWidth(),bounds.getHeight()));
                    int width=Math.max(1,(int)Math.ceil(bounds.getWidth()*scale)),height=Math.max(1,(int)Math.ceil(bounds.getHeight()*scale));
                    BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g=image.createGraphics();
                    try {
                        g.setColor(Color.WHITE);g.fillRect(0,0,width,height);
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
                        picture.draw(g,new Rectangle2D.Double(0,0,width,height));
                    } finally {g.dispose();}
                    Path target=output.resolve(file.getFileName().toString().replaceFirst("(?i)\\.emf$",".png"));
                    if(Files.exists(target))throw new IllegalArgumentException("Preview exists; refusing overwrite: "+target);
                    if(!ImageIO.write(image,"PNG",target.toFile()))throw new IllegalStateException("PNG writer unavailable");
                    count++;
                }
            }
        }
        System.out.println("Rendered PNG previews: "+count);
    }
}
