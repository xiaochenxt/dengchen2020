工具类集合，涵盖 JSON、Bean 拷贝、加密解密、摘要算法、日期时间、随机数、二维码、CSV、S3、图片压缩等。

JSON 处理（JsonUtils）：

```java
String json = JsonUtils.toJson(source);
String json = JsonUtils.toJsonIgnoreNull(source);
User user = JsonUtils.fromJson(json, User.class);
List<User> users = JsonUtils.fromJson(json, new TypeReference<List<User>>(){});
UserDTO dto = JsonUtils.convertValue(source, UserDTO.class);
ObjectNode obj = JsonUtils.createObjectNode();
ArrayNode arr = JsonUtils.createArrayNode();
boolean isJson = JsonUtils.isJsonObjectOrArray(str);
```

Bean 拷贝（BeanUtils）— 基于 CGLib 字节码生成，忽略 null 值：

```java
BeanUtils.copyProperties(source, target);
BeanUtils.copyProperties(source, target, "password");
UserRecord record = BeanUtils.convertValue(user, UserRecord.class);
```

加密解密（AESUtils / RSAUtils）：

```java
String key = AESUtils.generateKey(256);
String iv = AESUtils.generateIV();
String encrypted = AESUtils.encrypt("你好世界", key, iv);
String decrypted = AESUtils.decrypt(encrypted, key, iv);

KeyPair keyPair = RSAUtils.generateKeyPair();
String encrypted = RSAUtils.encrypt("你好世界", keyPair.getPublic());
String decrypted = RSAUtils.decrypt(encrypted, keyPair.getPrivate());
```

摘要算法（DigestUtils）：

```java
String md5 = DigestUtils.md5Hex("hello");
String sha256 = DigestUtils.sha256Hex("hello");
String fileMd5 = DigestUtils.md5Hex(new java.io.FileInputStream("/path/file.txt"));
```

日期时间（DateTimeUtils）：

```java
LocalDateTime dt = DateTimeUtils.localDateTime(new Date());
Date date = DateTimeUtils.date(LocalDateTime.now());
LocalDateTime begin = DateTimeUtils.beginOfDay(dt);
LocalDateTime end = DateTimeUtils.endOfDay(dt);
String str = DateTimeUtils.format(dt, "yyyy-MM-dd HH:mm:ss");
Date parsed = DateTimeUtils.parse(str, "yyyy-MM-dd HH:mm:ss");
```

随机数（RandomUtils / RandomStringUtils）— 实例式 API：

```java
String code = RandomStringUtils.insecure().nextNumeric(6);
String str = RandomStringUtils.insecure().nextAlphanumeric(16);
int num = RandomUtils.insecure().randomInt(0, 100);
```

二维码（QRCodeGenerator）— 位于 `io.github.dengchen2020.core.utils.image` 包，纯 Java 绘制与 PNG 输出，不依赖 AWT：

```java
QRCodeGenerator qr = QRCodeGenerator.builder().size(300).build();
qr.generate("https://example.com", outputStream);

QRCodeGenerator qr2 = QRCodeGenerator.builder().size(300).logo(logoBytes).build();
qr2.generate("https://example.com", outputStream);

String text = QRCodeGenerator.decode(pngBytes, null);
```

默认纠错级别为 Q；zxing 在极少数内容与 Q 级别的组合下存在上游编解码不自洽（同样内容改用 L/M/H 可正常识别），关键场景建议改用 M/H 或对生成结果做解码校验。

CSV 读写（CsvReader / CsvWriter）：

```java
var headerMap = Map.of("name", "姓名", "age", "年龄");
CsvWriter writer = new CsvWriter(outputStream, headerMap);
writer.writeHeader();
writer.writeRow(Map.of("name", "张三", "age", 25));
writer.close();

CsvReader reader = new CsvReader(inputStream);
reader.forEach(row -> System.out.println(row.get("姓名")));
reader.close();
```

S3 对象存储（S3Service）：

```java
S3Service s3 = new S3Service("https://s3.example.com", "ak", "sk", Region.CN_NORTH_1, null);
String url = s3.uploadFile("bucket", "key", inputStream, contentLength, "image/png");
ResponseInputStream<GetObjectResponse> res = s3.downloadFile("bucket", "key");
s3.deleteFile("bucket", "key");
```

预签名（S3PresignedService，与 S3Service 分离以降低 native-image 可达性）：

```java
S3PresignedService presigned = new S3PresignedService("https://s3.example.com", "ak", "sk", Region.CN_NORTH_1, null);
String downloadUrl = presigned.generatePresignedDownloadUrl("bucket", "key", Duration.ofHours(1));
S3PresignedUploadUrlInfo uploadInfo = presigned.generatePresignedUploadUrl("bucket", "key", Duration.ofHours(1));
```

图片压缩（ImageUtils）— 位于 `io.github.dengchen2020.core.utils.image` 包，纯 Java 实现的 PNG/JPEG 编解码，不依赖 java.desktop：

```java
ImageUtils.compression(inputStream, 0.8f, false, outputStream);
String base64 = ImageUtils.imgToBase64(new File("/path/image.jpg"), 0.8f, false);
// 对不透明 PNG 做调色板量化（有损减色），256 色可大幅缩小照片类 PNG
ImageUtils.compression(new File("/path/photo.png"), 0.6f, true, 256, outputStream);
```

支持 PNG（透明、调色板、16 位、隔行）与 JPEG（baseline、渐进式）解码；lossless 为 true 时输出 PNG（无损格式，使用 Up 过滤与 deflate 级别 4，速度与 ImageIO 相当，体积仅比最高压缩级别大约 5%，quality 不生效），为 false 时输出 JPEG（quality 控制质量），当前仅支持 PNG 与 JPEG 两种格式。colors 大于 0 时对完全不透明的 PNG 启用调色板量化（有损减色，2 到 256 色），视觉近似但体积显著缩小，例如 2048×2048 照片类 PNG 使用 256 色可缩减到约 30%。输出格式与输入一致时，若重编码后不小于原图则保留原图，避免压缩后反而变大；JPEG 重编码质量高于原图质量时会得到更大文件，只有低于原图质量的值才能真正缩小体积，而 PNG 无损重压缩只在原图未优化时才有收益。

图片处理（ImageProcessor）— 位于 `io.github.dengchen2020.core.utils.image` 包，纯 Java 实现缩放、旋转与图片水印，不依赖 AWT（文字水印需字体栅格化，已裁剪）：

```java
byte[] result = ImageProcessor.builder()
        .resize(800, 600)
        .rotate(90)
        .outputFormat("jpg")
        .compress(true)
        .compressionQuality(0.8f)
        .imageWatermark(logoBytes, ImageProcessor.WatermarkPosition.RIGHT_BOTTOM, 10, 100, 100, 0.6f)
        .build()
        .toBase64(inputStream);
```

其他工具：

```java
String uuid = StrUtils.uuidSimplified();
boolean hasText = StrUtils.hasText(str);
String ip = RequestUtils.getRemoteAddr();
String localIp = IPUtils.getLocalAddr();
long ipNum = IPUtils.ipv4ToLong("192.168.1.1");
```

依赖均为 optional，按需引入对应 maven 依赖即可使用。
