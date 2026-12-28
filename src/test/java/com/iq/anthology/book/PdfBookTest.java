package com.iq.anthology.book;

import static org.assertj.core.api.Assertions.assertThat;

import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.CFFFont;
import com.lowagie.text.pdf.PRStream;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.RandomAccessFileOrArray;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PdfBookTest {

    private static final String LONG = "같은 책을 읽고도 서로 다른 문장에 멈춘다는 게 신기했다. ".repeat(120);

    private final Manuscript manuscript = new Manuscript(
            "urn:uuid:00000000-0000-0000-0000-000000000001",
            "일단 나부터 읽어 봅니다",
            "마틴 파울러, 『리팩터링』",
            "마틴 파울러, 『리팩터링』을 읽고",
            "함께 읽었습니다.",
            LocalDate.of(2026, 12, 1),
            List.of(
                    new Manuscript.Piece(1, "코드보다 나를 먼저", "감자", "짧은 밑줄", LONG + "\n\n" + LONG),
                    new Manuscript.Piece(2, "이름을 바꾸는 용기", "구름(김민수)", null, "본문")),
            List.of("가장 오래 붙든 문장은?"),
            "용어사전");

    @Test
    void A5_PDF에_글꼴을_넣고_여러_쪽으로_만든다() {
        byte[] pdf = PdfBook.write(manuscript);
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);

        assertThat(raw).startsWith("%PDF-");
        assertThat(raw).contains("NanumMyeongjo");
        // A5 = 420 x 595pt
        assertThat(raw).containsPattern("/MediaBox\\s*\\[0 0 419\\.\\d+ 595\\.\\d+\\]|/MediaBox\\s*\\[0 0 420 595\\]");
        assertThat(pageCount(raw)).isGreaterThanOrEqualTo(7); // 표제, 소개, 차례, 글 2편(첫 편은 여러 쪽), 부록, 판권
    }

    @Test
    void 파일_이름에_인쇄용을_붙인다() {
        assertThat(PdfBook.fileName(manuscript)).isEqualTo("일단 나부터 읽어 봅니다 (A5 인쇄용).pdf");
    }

    @Test
    void 나눔명조에_없는_한자와_가나와_악센트_글자도_빠지지_않는다() throws IOException {
        String body = "공자(孔子)는 『論語』에서 물었다. 太郎는 그 말을 오래 붙들었다. José Arcadio와 García Márquez를 읽었다. "
                + "吾輩は猫である。名前はまだ無い。カタカナも書く。 ① 하나 ② 둘.";

        String text = squeezed(String.join("", pages(PdfBook.write(pieceOf("배우고 익히면", body)))));

        assertThat(text).contains("공자(孔子)는『論語』에서물었다.", "太郎는", "JoséArcadio와GarcíaMárquez를",
                "吾輩は猫である。名前はまだ無い。カタカナも書く。", "①하나②둘.");
    }

    @Test
    void 원고의_글은_어디에_찍히든_본명조를_함께_쓴다() throws IOException {
        Manuscript everywhere = new Manuscript("urn:uuid:00000000-0000-0000-0000-000000000001", "題目 문집",
                "孔子, 『論語』", "孔子, 『論語』를 읽고", "紹介하는 글", LocalDate.of(2026, 12, 1),
                List.of(new Manuscript.Piece(1, "첫 章", "筆名", "引用한 밑줄", "本文입니다."),
                        new Manuscript.Piece(2, "둘째 글", "구름", null, "본문")),
                List.of("質問 하나"), "附錄입니다.",
                List.of(new Manuscript.TalkDay("10월 21일", List.of(new Manuscript.TalkLine("話者", "對話입니다.", 1)))));

        List<String> pages = pages(PdfBook.write(everywhere));
        String text = squeezed(String.join("", pages));

        assertThat(text).contains("題目문집", "紹介하는글", "質問하나", "引用한밑줄", "本文입니다.", "話者", "對話입니다.", "附錄입니다.");
        assertThat(count(text, "孔子,『論語』를읽고")).isEqualTo(2); // 표제지, 판권
        assertThat(count(text, "—孔子,『論語』")).isEqualTo(1); // 밑줄의 출처
        assertThat(count(text, "첫章")).isEqualTo(2); // 차례(굵은 글씨), 글 머리
        assertThat(count(text, "筆名")).isEqualTo(3); // 차례, 글 머리, 지은이
        // 두 번 조판해 얻은 차례의 쪽번호는 글꼴이 섞여도 맞다: 둘째 글은 5쪽에서 시작한다
        assertThat(squeezed(pages.get(2))).contains("첫章4", "둘째글5");
        assertThat(squeezed(pages.get(4))).startsWith("구름둘째글");
    }

    @Test
    void 탭은_공백으로_찍는다() throws IOException {
        String text = String.join("", pages(PdfBook.write(pieceOf("제목", "첫째\t둘째\t셋째"))));

        assertThat(text).contains("첫째 둘째 셋째");
    }

    @Test
    void 한글만_있는_원고에는_본명조를_넣지_않고_한자가_있어도_쓴_글자만_넣는다() {
        byte[] plain = PdfBook.write(pieceOf("제목", "논어를 읽었다."));
        byte[] hanja = PdfBook.write(pieceOf("제목", "論語를 읽었다."));

        assertThat(new String(plain, StandardCharsets.ISO_8859_1)).doesNotContain("NotoSerifKR");
        assertThat(new String(hanja, StandardCharsets.ISO_8859_1)).contains("NotoSerifKR");
        assertThat(hanja.length - plain.length).isLessThan(200_000); // 본명조 전체는 7.6MB다
    }

    /**
     * 본명조는 CID 글꼴이고 OpenPDF는 본문에 글리프 번호를 적는다. 묻힌 글꼴의 CID가 글리프 번호와 다르면
     * 글자를 긁을 때는 멀쩡해도 뷰어와 인쇄기는 한자·한글 자리에 빈칸이나 엉뚱한 글자를 찍는다.
     */
    @Test
    void 묻힌_본명조의_CID는_글리프_번호와_같다() throws IOException {
        int[] cids = cidsOfEmbeddedCff(PdfBook.write(pieceOf("제목", "論語를 읽었다.")));

        assertThat(cids.length).isGreaterThan(20_000);
        for (int glyph = 0; glyph < cids.length; glyph++) {
            assertThat(cids[glyph]).as("글리프 %d의 CID", glyph).isEqualTo(glyph);
        }
    }

    @Test
    void 글꼴이_바뀌는_자리에서_괄호와_로마자_낱말이_줄_끝에서_갈라지지_않는다() throws IOException {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 300; i++) { // 앞 낱말 길이를 바꿔 가며 줄의 모든 자리에 오게 한다
            body.append("가".repeat(1 + i % 7)).append(" 논어(論語)는 『孟子』와 García를 영하 25℃에 ");
        }

        List<String> lines = new ArrayList<>();
        for (String page : pages(PdfBook.write(pieceOf("제목", body.toString())))) {
            page.lines().map(String::strip).filter(line -> !line.isEmpty()).forEach(lines::add);
        }

        assertThat(lines).hasSizeGreaterThan(100);
        assertThat(lines).noneMatch(line -> line.endsWith("(") || line.endsWith("『"));
        assertThat(lines).noneMatch(line -> line.startsWith(")") || line.startsWith("』") || line.startsWith("℃"));
        assertThat(lines).noneMatch(line -> line.matches(".*G(a(r(c(í)?)?)?)?"));
    }

    @Test
    void 두_글꼴에_없는_글자는_뜻이_같은_글자로_찍거나_빼고_무엇이_빠지는지_알려_준다() throws IOException {
        Manuscript odd = pieceOf("제목", "물은 H₂O, 설탕은 ⅓ 컵. Žižek을 읽었다. 좋았다 😀 정말로. 가\u200B나 ❤\uFE0F 술을 飲む. x\u030C표.");

        String text = squeezed(String.join("", pages(PdfBook.write(odd))));

        assertThat(text).contains("H2O", "1/3컵", "Zizek을읽었다.", "좋았다정말로.", "가나", "술을む.", "x표.");
        // 악센트를 잃은 글자, 빠진 이모지, 본명조 한국어판에 없는 일본식 한자, 한 글자로 합쳐지지 않는 결합 부호
        assertThat(PdfBook.unprintable(odd)).containsExactly("Ž", "ž", "😀", "❤\uFE0F", "飲", "x\u030C");
    }

    @Test
    void 찍히지_않는_글자는_원고의_어느_자리에_있든_나온_순서대로_한_번씩_알려_준다() {
        Manuscript emoji = new Manuscript("urn:uuid:00000000-0000-0000-0000-000000000001", "문집 🎉",
                "마틴 파울러, 『리팩터링』 🔧", "마틴 파울러, 『리팩터링』 🔧을 읽고", "소개 📖", LocalDate.of(2026, 12, 1),
                List.of(new Manuscript.Piece(1, "제목 ✔", "감자🥔", "밑줄 🖍", "본문 😀 그리고 또 😀 와 🎉")),
                List.of("질문 👍🏽"), "부록 📎",
                List.of(new Manuscript.TalkDay("10월 21일", List.of(new Manuscript.TalkLine("구름🌥", "말 👨‍👩‍👧", 1)))));

        assertThat(PdfBook.unprintable(emoji))
                .containsExactly("🎉", "🔧", "📖", "👍🏽", "🥔", "✔", "🖍", "😀", "🌥", "👨‍👩‍👧", "📎");
    }

    @Test
    void 한글과_한자와_가나와_악센트_글자만_있으면_알릴_글자가_없다() {
        assertThat(PdfBook.unprintable(manuscript)).isEmpty();
        assertThat(PdfBook.unprintable(pieceOf("『論語』를 읽고", "太郎와 José García Márquez. 吾輩は猫である。 ① 첫째\t둘째")))
                .isEmpty();
    }

    /** unprintable은 보통 굵기의 나눔명조만 본다. 굵은 나눔명조가 가진 글자가 달라지면 그 전제가 깨진다. */
    @Test
    void 나눔명조는_보통_굵기와_굵은_글꼴이_같은_글자를_가진다() throws Exception {
        BaseFont regular = font("NanumMyeongjo-Regular.ttf");
        BaseFont bold = font("NanumMyeongjo-Bold.ttf");

        for (int codePoint = 0; codePoint <= 0xFFFF; codePoint++) {
            assertThat(bold.charExists(codePoint)).as("U+%04X", codePoint).isEqualTo(regular.charExists(codePoint));
        }
    }

    @Test
    void 표제가_두_줄로_넘어가도_줄이_겹치지_않는다() throws IOException {
        // 표제는 22pt다. 줄 간격을 문단의 기본 크기(12pt)로 계산하면 16.2pt가 되어 둘째 줄이 첫 줄에 겹친다
        Manuscript longTitle = new Manuscript(manuscript.identifier(),
                "가나다라마바사아자차 카타파하 가나다라마바사아자차 카타파하 가나다라", manuscript.citation(),
                manuscript.readLine(), manuscript.introduction(), manuscript.closedOn(), manuscript.pieces());

        String titlePage = new String(new PdfReader(PdfBook.write(longTitle)).getPageContent(1),
                StandardCharsets.ISO_8859_1);

        assertThat(count(titlePage, " -29.7 Td")).isGreaterThanOrEqualTo(2); // 표제 두 줄 모두 22pt × 1.35
        assertThat(titlePage).doesNotContain(" -16.2 Td");
    }

    private static Manuscript pieceOf(String title, String body) {
        return new Manuscript("urn:uuid:00000000-0000-0000-0000-000000000001", "일단 나부터 읽어 봅니다",
                "마틴 파울러, 『리팩터링』", "마틴 파울러, 『리팩터링』을 읽고", null, LocalDate.of(2026, 12, 1),
                List.of(new Manuscript.Piece(1, title, "감자", null, body)));
    }

    /** 쪽마다 뽑은 글. 뽑는 도구가 글꼴이 바뀌는 자리에 공백을 끼워 넣기도 해서, 글자만 볼 때는 squeezed로 공백을 지운다. */
    private static List<String> pages(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        List<String> pages = new ArrayList<>();
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            pages.add(extractor.getTextFromPage(page) + "\n");
        }
        return pages;
    }

    private static String squeezed(String text) {
        return text.replaceAll("\\s+", "");
    }

    private static int count(String text, String word) {
        return text.split(Pattern.quote(word), -1).length - 1;
    }

    /** PDF에 묻힌 CFF 글꼴의 charset을 읽는다. 돌려주는 배열의 n번째가 글리프 n의 CID다. */
    private static int[] cidsOfEmbeddedCff(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        for (int number = 1; number < reader.getXrefSize(); number++) {
            if (reader.getPdfObject(number) instanceof PRStream stream
                    && new PdfName("CIDFontType0C").equals(stream.get(PdfName.SUBTYPE))) {
                byte[] bytes = PdfReader.getStreamBytes(stream);
                Cff layout = new Cff(bytes);
                ByteBuffer cff = ByteBuffer.wrap(bytes);
                int[] cids = new int[Short.toUnsignedInt(cff.getShort(layout.charStrings()))];
                cff.position(layout.charset());
                int format = cff.get();
                for (int glyph = 1; glyph < cids.length; ) { // 글리프 0(.notdef)은 표에 없고 CID도 0이다
                    int first = Short.toUnsignedInt(cff.getShort());
                    int more = format == 0 ? 0 : format == 1 ? Byte.toUnsignedInt(cff.get()) : Short.toUnsignedInt(cff.getShort());
                    for (int i = 0; i <= more && glyph < cids.length; i++) {
                        cids[glyph++] = first + i;
                    }
                }
                return cids;
            }
        }
        throw new AssertionError("PDF에 CFF 글꼴이 없어요.");
    }

    private static BaseFont font(String file) throws Exception {
        try (InputStream in = PdfBookTest.class.getResourceAsStream("/fonts/" + file)) {
            return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, BaseFont.CACHED, in.readAllBytes(), null);
        }
    }

    private static int pageCount(String raw) {
        Matcher matcher = Pattern.compile("/Type\\s*/Page[^s]").matcher(raw);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    /** CFF 글꼴 안에서 charset과 글리프 목록이 놓인 자리. */
    private static final class Cff extends CFFFont {

        Cff(byte[] cff) {
            super(new RandomAccessFileOrArray(cff));
        }

        int charset() {
            return fonts[0].charsetOffset;
        }

        int charStrings() {
            return fonts[0].charstringsOffset;
        }
    }
}
