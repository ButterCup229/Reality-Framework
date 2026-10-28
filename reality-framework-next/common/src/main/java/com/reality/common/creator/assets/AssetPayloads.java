package com.reality.common.creator.assets;
import com.google.gson.JsonObject;
import com.reality.core.creator.appearance.VisualAssetReference;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.ImageOutputStreamImpl;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.zip.CRC32;

/** Validated immutable asset bytes and bounded codecs, independent of editor graphs. */
public final class AssetPayloads {
    private AssetPayloads() {
    }
    public static final int MAX_ASSETS = 48;
    public static final int MAX_INPUT_BYTES = 1_000_000;
    public static final int MAX_DIMENSION = 4096;
    public static final long MAX_PIXELS = 16_777_216L;
    public static final long MAX_TOTAL_DECODED_PIXELS = MAX_PIXELS * 4;
    public static final int MAX_OUTPUT_BYTES = 4_000_000;
    public static final int MAX_TOTAL_OUTPUT_BYTES = 8_000_000;
    public static final int MAX_GENERATED_ITEM_EDGES = 16_384;
    private static final byte[] PNG_SIGNATURE = {
        (byte) 137, 80, 78, 71, 13, 10, 26, 10
    };
    public enum Format {
        PNG, MODEL
    }
    public static final class PreparedAsset {
        private final String hash;
        private final int width, height;
        private final byte[] bytes;
        private final boolean generatedGeometryValidated;
        private final Format format;
        private PreparedAsset(byte[] png, int width, int height, boolean generatedGeometryValidated) {
            this(png,width,height,generatedGeometryValidated,Format.PNG);
        }
        private PreparedAsset(byte[] png, int width, int height, boolean generatedGeometryValidated,Format format) {
            this.bytes = png.clone();
            this.hash = sha256(png);
            this.width = width;
            this.height = height;
            this.generatedGeometryValidated = generatedGeometryValidated;
            this.format=format;
        }
        public String hash() {
            return hash;
        }
        public Format format() {
            return format;
        }
        public String extension(){
            return format==Format.PNG?".png":".json";
        }
        public String mimeType() {
            return format==Format.PNG?"image/png":"application/json";
        }
        public int size() {
            return bytes.length;
        }
        public int width() {
            return width;
        }
        public int height() {
            return height;
        }
        public byte[] bytes() {
            return bytes.clone();
        }
        public com.reality.core.creator.appearance.TextureAnimation animation(){
            return format==Format.PNG?TextureAnimationPng.read(bytes,width,height):null;
        }
        public boolean generatedGeometryValidated() {
            return generatedGeometryValidated;
        }
    }
    public static PreparedAsset decodeModelTexture(JsonObject asset,long pixels){
        var texture=decodeTexture(asset,pixels,false);
        if(texture.animation()!=null)throw invalid("自定义网格内动画贴图尚未支持，请使用网格动画或静态基础贴图");
        return texture;
    }
    public static PreparedAsset modelWhiteTexture(){
        var image=new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,0xffffffff);
        return modelImage(image);
    }
    public static PreparedAsset modelAlpha(PreparedAsset source,String mode,double factor,double cutoff){
        if(mode.equals("BLEND"))return source;
        try{
            var image=ImageIO.read(new ByteArrayInputStream(source.bytes()));
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
                int argb=image.getRGB(x,y);
                boolean opaque=mode.equals("OPAQUE")||((argb>>>24)/255d)*factor>=cutoff;
                image.setRGB(x,y,(argb&0xffffff)|(opaque?0xff000000:0));
            }
            return modelImage(image);
        }
        catch(IOException error){
            throw invalid("模型内贴图解码失败");
        }
    }
    private static PreparedAsset modelImage(BufferedImage image){
        try(var output=new BoundedImageOutput(MAX_OUTPUT_BYTES)){
            if(!ImageIO.write(image,"PNG",output))throw invalid("模型贴图编码失败");
            return new PreparedAsset(output.toByteArray(),image.getWidth(),image.getHeight(),false);
        }
        catch(IOException error){
            throw invalid("模型贴图编码失败");
        }
    }

    private static PreparedAsset decodeTexture(JsonObject asset, long remainingPixels) {
        return decodeTexture(asset, remainingPixels, true);
    }
    public static PreparedAsset decodeTexture(JsonObject asset, long remainingPixels, boolean generatedGeometry) {
        if (!text(asset, "kind", "").equals("texture")) throw invalid("贴图引用不能指向模型");
        String name = text(asset, "name", "");
        if (name.length() > 160) throw invalid("素材名称过长");
        String data = text(asset, "data", "");
        String prefix;
        boolean png;
        if (data.startsWith("data:image/png;base64,")) {
            prefix = "data:image/png;base64,";
            png = true;
        }
        else if (data.startsWith("data:image/jpeg;base64,")) {
            prefix = "data:image/jpeg;base64,";
            png = false;
        }
        else if (data.startsWith("data:image/webp;")) throw invalid("WebP 游戏发布暂未接通，请先转换为 PNG 或 JPEG");
        else throw invalid("仅接受内嵌 PNG / JPEG；禁止 URL、文件路径及外部引用");
        int encodedLength = data.length() - prefix.length();
        if (encodedLength == 0 || encodedLength > 4 * ((MAX_INPUT_BYTES + 2) / 3)) throw invalid("贴图输入超过 1 MB 或为空");
        String encoded = data.substring(prefix.length());
        byte[] input;
        try {
            input = Base64.getDecoder().decode(encoded);
        }
        catch (IllegalArgumentException e) {
            throw invalid("贴图 base64 损坏");
        }
        if (input.length > MAX_INPUT_BYTES || !Base64.getEncoder().encodeToString(input).equals(encoded)) throw invalid("贴图编码或容量无效");
        if (png) input = validatePng(input);
        else validateJpeg(input);
        ImageReader reader = null;
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid("无法识别贴图编码");
            reader = readers.next();
            String actual = reader.getFormatName();
            if (!(png ? actual.equalsIgnoreCase("png") : actual.equalsIgnoreCase("jpeg"))) throw invalid("贴图 MIME 与实际编码不同");
            var warnings = new ArrayList<String>();
            reader.addIIOReadWarningListener((r, warning) -> warnings.add(warning));
            reader.setInput(stream, false, true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            validateDimensions(width, height);
            if ((long) width * height > remainingPixels) throw invalid("本次发布贴图累计解码像素超过容量，请分批发布或降低尺寸");
            if (reader.getNumImages(true) != 1) throw invalid("不支持多帧贴图");
            BufferedImage decoded = reader.read(0);
            if (decoded == null || decoded.getWidth() != width || decoded.getHeight() != height || !warnings.isEmpty())
                throw invalid("贴图解码不完整或损坏");
            // Re-encode pixels only: filenames, ICC/EXIF/text chunks and third-party metadata never get published.
            var normalized = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            try {
                var graphics = normalized.createGraphics();
                try {
                    graphics.drawImage(decoded, 0, 0, null);
                }
                finally {
                    graphics.dispose();
                }
                if (generatedGeometry) validateGeneratedItemGeometry(normalized);
                var output = new BoundedImageOutput(MAX_OUTPUT_BYTES);
                try (output) {
                    if (!ImageIO.write(normalized, "PNG", output)) throw invalid("PNG 编码器不可用");
                }
                var animation=asset.has("animation")?new com.google.gson.Gson().fromJson(asset.get("animation"),com.reality.core.creator.appearance.TextureAnimation.class):null;
                if(animation!=null)animation.validateSheet(width,height);
                return new PreparedAsset(TextureAnimationPng.attach(output.toByteArray(),animation), width, height, generatedGeometry);
            }
            finally {
                decoded.flush();
                normalized.flush();
            }
        }
        catch (IOException e) {
            throw new IllegalArgumentException("贴图解码或规范化失败（输出最多 4 MB）", e);
        }
        finally {
            if (reader != null) reader.dispose();
        }
    }

    /** Validate downloaded bytes before native atlas upload/baking. Does not rewrite the supplied
    * PNG or change its content hash; decoding uses a metadata-sanitized in-memory view only. */
    public static void validatePublishedItemPng(byte[] png, int expectedWidth, int expectedHeight) {
        validatePublishedPng(png, expectedWidth, expectedHeight, VisualAssetReference.ITEM_TEXTURE);
    }

    /** Native entity UVs do not extrude alpha boundaries into generated item geometry. */
    public static void validatePublishedEntityPng(byte[] png, int expectedWidth, int expectedHeight) {
        validatePublishedPng(png, expectedWidth, expectedHeight, VisualAssetReference.ENTITY_TEXTURE);
    }

    /** Category-aware payload validation; format, dimensions and decode budgets remain identical. */
    public static void validatePublishedPng(byte[] png, int expectedWidth, int expectedHeight, String category) {
        if (category == null || !Set.of(VisualAssetReference.ITEM_TEXTURE, VisualAssetReference.BLOCK_TEXTURE, VisualAssetReference.ENTITY_TEXTURE).contains(category))
            throw invalid("已发布贴图类别未支持");
        Objects.requireNonNull(png);
        if (png.length == 0 || png.length > MAX_OUTPUT_BYTES) throw invalid("已发布 PNG 为空或超过 4 MB");
        validateDimensions(expectedWidth, expectedHeight);
        byte[] sanitized = validatePng(png);
        TextureAnimationPng.read(png,expectedWidth,expectedHeight);
        ImageReader reader = null;
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(sanitized))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid("无法识别已发布 PNG");
            reader = readers.next();
            if (!reader.getFormatName().equalsIgnoreCase("png")) throw invalid("已发布贴图不是 PNG");
            var warnings = new ArrayList<String>();
            reader.addIIOReadWarningListener((r, warning) -> warnings.add(warning));
            reader.setInput(stream, false, true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            validateDimensions(width, height);
            if (width != expectedWidth || height != expectedHeight) throw invalid("已发布贴图尺寸与声明不一致");
            if (reader.getNumImages(true) != 1) throw invalid("已发布贴图不能包含多帧");
            BufferedImage decoded = reader.read(0);
            try {
                if (decoded == null || decoded.getWidth() != width || decoded.getHeight() != height || !warnings.isEmpty())
                    throw invalid("已发布 PNG 解码不完整或损坏");
                if (!VisualAssetReference.ENTITY_TEXTURE.equals(category)) validateGeneratedItemGeometry(decoded);
            }
            finally {
                if (decoded != null) decoded.flush();
            }
        }
        catch (IOException e) {
            throw new IllegalArgumentException("已发布 PNG 校验失败", e);
        }
        finally {
            if (reader != null) reader.dispose();
        }
    }

    private static void validateGeneratedItemGeometry(BufferedImage image) {
        // Vanilla item/generated extrudes alpha transitions into side geometry. A tiny compressed
        // checkerboard can otherwise turn into millions of edges. Only one row of booleans is kept.
        boolean[] previousRow = new boolean[image.getWidth()];
        int edges = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            boolean left = false;
            for (int x = 0; x < image.getWidth(); x++) {
                boolean solid = (image.getRGB(x, y) >>> 24) != 0;
                if (solid != left) edges++;
                if (solid != previousRow[x]) edges++;
                if (edges > MAX_GENERATED_ITEM_EDGES) throw invalid("贴图透明边界过于复杂：最多 16384 条；请简化透明轮廓，未自动修改原图");
                left = solid;
                previousRow[x] = solid;
            }
            if (left) edges++;
        }
        for (boolean solid : previousRow) if (solid) edges++;
        if (edges > MAX_GENERATED_ITEM_EDGES) throw invalid("贴图透明边界过于复杂：最多 16384 条；请简化透明轮廓，未自动修改原图");
    }

    private static void validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION || (long) width * height > MAX_PIXELS)
            throw invalid("贴图尺寸无效：最大 4096 × 4096 / 16777216 像素");
    }
    private static byte[] validatePng(byte[] bytes) {
        if (bytes.length < 33 || !java.util.Arrays.equals(PNG_SIGNATURE, java.util.Arrays.copyOf(bytes, 8))) throw invalid("PNG 文件头无效");
        var sanitized = new ByteArrayOutputStream(bytes.length);
        sanitized.writeBytes(PNG_SIGNATURE);
        int offset = 8, chunks = 0;
        boolean header = false, pixels = false;
        var singletons = new java.util.HashSet<String>();
        while (offset < bytes.length) {
            if (++chunks > 4096 || offset > bytes.length - 12) throw invalid("PNG 分块不完整");
            long length = unsignedInt(bytes, offset);
            if (length > bytes.length - offset - 12) throw invalid("PNG 分块容量无效");
            int size = (int) length;
            String type = new String(bytes, offset + 4, 4, StandardCharsets.US_ASCII);
            var crc = new CRC32();
            crc.update(bytes, offset + 4, size + 4);
            if (crc.getValue() != unsignedInt(bytes, offset + 8 + size)) throw invalid("PNG 分块校验失败");
            if (!header && !type.equals("IHDR")) throw invalid("PNG 缺少起始尺寸块");
            if (type.equals("IHDR")) {
                if (header || size != 13) throw invalid("PNG 尺寸块无效");
                long width = unsignedInt(bytes, offset + 8), height = unsignedInt(bytes, offset + 12);
                if (width > Integer.MAX_VALUE || height > Integer.MAX_VALUE) throw invalid("PNG 尺寸溢出");
                validateDimensions((int) width, (int) height);
                header = true;
            }
            if (Set.of("acTL", "fcTL", "fdAT").contains(type)) throw invalid("不支持 APNG / 多帧贴图");
            if (type.equals("IDAT")) pixels = true;
            // Strip unused textual/EXIF metadata before decoding, avoiding compressed metadata bombs.
            // Keep color interpretation and alpha; bound the only retained compressed metadata (ICC).
            boolean retained = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "sBIT", "iCCP").contains(type);
            if (!retained && (bytes[offset + 4] & 32) == 0) throw invalid("PNG 含不支持的关键分块");
            if (retained && !type.equals("IDAT") && !singletons.add(type)) throw invalid("PNG 包含重复的单实例分块");
            if (type.equals("iCCP")) validatePngProfile(bytes, offset + 8, size);
            if (retained) sanitized.write(bytes, offset, size + 12);
            offset += size + 12;
            if (type.equals("IEND")) {
                if (size != 0 || !pixels || offset != bytes.length) throw invalid("PNG 结束块或尾部数据无效");
                return sanitized.toByteArray();
            }
        }
        throw invalid("PNG 缺少结束块");
    }
    private static void validatePngProfile(byte[] bytes, int start, int length) {
        int end = start + length, zero = start;
        while (zero < end && zero - start <= 79 && bytes[zero] != 0) zero++;
        if (zero == start || zero - start > 79 || zero > end - 2 || bytes[zero] != 0 || bytes[zero + 1] != 0)
            throw invalid("PNG ICC 颜色配置无效");
        try (var input = new java.util.zip.InflaterInputStream(new ByteArrayInputStream(bytes, zero + 2, end - zero - 2))) {
            if (input.readNBytes(1_048_577).length > 1_048_576) throw invalid("PNG ICC 颜色配置展开后超过容量");
        }
        catch (IOException e) {
            throw new IllegalArgumentException("PNG ICC 颜色配置损坏", e);
        }
    }
    private static void validateJpeg(byte[] bytes) {
        if (bytes.length < 4 || (bytes[0] & 255) != 255 || (bytes[1] & 255) != 216) throw invalid("JPEG 文件头无效");
        int offset = 2;
        boolean entropy = false, scan = false;
        while (offset < bytes.length) {
            if (entropy) {
                while (offset < bytes.length && (bytes[offset] & 255) != 255) offset++;
            }
            if (offset >= bytes.length || (bytes[offset++] & 255) != 255) throw invalid("JPEG 标记损坏");
            while (offset < bytes.length && (bytes[offset] & 255) == 255) offset++;
            if (offset >= bytes.length) throw invalid("JPEG 标记不完整");
            int marker = bytes[offset++] & 255;
            if (entropy && (marker == 0 || marker >= 208 && marker <= 215)) continue;
            entropy = false;
            if (marker == 217) {
                if (!scan || offset != bytes.length) throw invalid("JPEG 存在多帧或尾部数据");
                return;
            }
            if (marker == 0 || marker == 216 || marker >= 208 && marker <= 215) throw invalid("JPEG 多帧或标记无效");
            if (offset > bytes.length - 2) throw invalid("JPEG 分块不完整");
            int size = (bytes[offset] & 255) << 8 | bytes[offset + 1] & 255;
            if (size < 2 || size > bytes.length - offset) throw invalid("JPEG 分块容量无效");
            if (marker == 226 && size >= 6 && bytes[offset + 2] == 'M' && bytes[offset + 3] == 'P'
                && bytes[offset + 4] == 'F' && bytes[offset + 5] == 0) throw invalid("不支持 MPO / 多图片 JPEG");
            if (marker == 218) {
                entropy = true;
                scan = true;
            }
            offset += size;
        }
        throw invalid("JPEG 缺少结束标记");
    }
    private static long unsignedInt(byte[] bytes, int offset) {
        return ((long) (bytes[offset] & 255) << 24) | ((long) (bytes[offset + 1] & 255) << 16)
        | ((long) (bytes[offset + 2] & 255) << 8) | (bytes[offset + 3] & 255);
    }
    /** ImageIO needs seeking for chunk lengths; cap memory before every write, not after an unbounded encode. */
    private static final class BoundedImageOutput extends ImageOutputStreamImpl {
        private final int limit;
        private byte[] buffer = new byte[8192];
        private int used;
        private BoundedImageOutput(int limit) {
            this.limit = limit;
        }
        @Override public int read() throws IOException {
            checkClosed();
            bitOffset = 0;
            return streamPos >= used ? -1 : buffer[(int) streamPos++] & 255;
        }
        @Override public int read(byte[] data, int offset, int length) throws IOException {
            checkClosed();
            Objects.checkFromIndexSize(offset, length, data.length);
            bitOffset = 0;
            if (length == 0) return 0;
            if (streamPos >= used) return -1;
            int count = (int) Math.min(length, used - streamPos);
            System.arraycopy(buffer, (int) streamPos, data, offset, count);
            streamPos += count;
            return count;
        }
        @Override public void write(int value) throws IOException {
            capacity(1);
            buffer[(int) streamPos++] = (byte) value;
            used = Math.max(used, (int) streamPos);
        }
        @Override public void write(byte[] data, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, data.length);
            capacity(length);
            System.arraycopy(data, offset, buffer, (int) streamPos, length);
            streamPos += length;
            used = Math.max(used, (int) streamPos);
        }
        @Override public void seek(long position) throws IOException {
            if (position < 0 || position > limit) throw new IOException("PNG output seek exceeds capacity");
            super.seek(position);
        }
        @Override public long length() {
            return used;
        }
        private void capacity(int added) throws IOException {
            checkClosed();
            if (added > limit - streamPos) throw new IOException("PNG output exceeds capacity");
            bitOffset = 0;
            int needed = (int) streamPos + added;
            if (needed > buffer.length) buffer = java.util.Arrays.copyOf(buffer, Math.min(limit, Math.max(needed, buffer.length * 2)));
        }
        byte[] toByteArray() {
            return java.util.Arrays.copyOf(buffer, used);
        }
    }

    /** Encodes first, checks authored mesh usage, then enforces budgets before exposing bytes.
    * The validation callback runs synchronously; this API never schedules work or accesses a world. */
    public static PreparedModel prepareModel(PublishedMesh mesh, java.util.function.Consumer<PublishedMesh> validation,
        long remainingPixels) {
        byte[] bytes = mesh.encode();
        validation.accept(mesh);
        if (bytes.length > MAX_OUTPUT_BYTES) throw invalid("规范化模型超过 4 MB，请简化网格");
        long pixels = mesh.materials().stream().mapToLong(m -> (long) m.width() * m.height()).sum();
        if (pixels > remainingPixels) throw invalid("模型和贴图总解码容量超限");
        var asset = new PreparedAsset(bytes, 4096, (int) Math.max(1, (pixels + 4095) / 4096), false, Format.MODEL);
        return new PreparedModel(asset, pixels);
    }
    public record PreparedModel(PreparedAsset asset, long decodedPixels) {
    }
    private static String text(JsonObject object, String key, String fallback) {
        if (!object.has(key) || object.get(key).isJsonNull()) return fallback;
        if (!object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isString()) throw invalid("素材字段必须是文本：" + key);
        return object.get(key).getAsString();
    }
    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        }
        catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
