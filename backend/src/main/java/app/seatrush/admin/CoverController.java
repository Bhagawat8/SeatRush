package app.seatrush.admin;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
class CoverController {
    private final JdbcClient db;
    CoverController(JdbcClient db) { this.db = db; }

    @PostMapping("/api/admin/covers")
    Map<String,String> upload(@RequestParam MultipartFile file) {
        try (var input = ImageIO.createImageInputStream(file.getInputStream())) {
            var formats = ImageIO.getImageReaders(input);
            if (!formats.hasNext()) throw new IOException();
            var reader = formats.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) throw new IOException();
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 64 || height < 64 || (long) width * height > 4000000) throw new IOException();
                int w = Math.min(1000, width);
                var result = new BufferedImage(w, Math.max(1,height*w/width), BufferedImage.TYPE_INT_RGB);
                var g = result.createGraphics();
                try {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, w, result.getHeight());
                    g.drawImage(reader.read(0),0,0,w,result.getHeight(),null);
                }
                finally { g.dispose(); }
                var buffer = new ByteArrayOutputStream();
                ImageIO.write(result, "jpeg", buffer);
                if (buffer.size() > 1000000) throw new IOException();
                UUID id = db.sql("INSERT INTO covers(jpeg) VALUES (?) RETURNING id")
                    .param(buffer.toByteArray()).query(UUID.class).single();
                return Map.of("slug","cover-"+id);
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    @GetMapping(value="/images/cover-{id}.jpg", produces=MediaType.IMAGE_JPEG_VALUE)
    org.springframework.http.ResponseEntity<byte[]> cover(@PathVariable UUID id) {
        byte[] bytes = db.sql("SELECT jpeg FROM covers WHERE id=?").param(id)
            .query((r,n)->r.getBytes(1)).optional().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return org.springframework.http.ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.maxAge(1, java.util.concurrent.TimeUnit.DAYS).cachePublic().immutable())
            .body(bytes);
    }
}
