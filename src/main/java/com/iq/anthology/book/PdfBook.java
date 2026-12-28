package com.iq.anthology.book;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.SplitCharacter;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.CFFFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfChunk;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.RandomAccessFileOrArray;
import com.lowagie.text.pdf.draw.DottedLineSeparator;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.text.Normalizer;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 종이책 주문형 출판(POD)용 PDF. 부크크·교보 퍼플의 A5 판형(148×210mm)에 맞춘다.
 *
 * <p>구성: 표제지 → 도서 소개·질문 → 차례(쪽번호) → 독후감(새 쪽에서 시작) → 부록 → 지은이.
 * 차례에 쪽번호를 넣으려고 두 번 조판한다. 첫 번째로 각 글이 시작하는 쪽을 재고, 두 번째에 그 번호를 쓴다.
 * 차례가 차지하는 쪽 수는 글 개수에만 달려 있어서 두 번 사이에 쪽이 밀리지 않는다.
 *
 * <p>글꼴: 나눔명조로 찍고, 나눔명조에 없는 글자(한자, 가나, 악센트 붙은 로마자, 원문자 등)는 글자마다 본명조로 찍는다.
 * 두 글꼴 어디에도 없는 글자(이모지 등)는 PDF에 제대로 찍히지 않는다. 어떤 글자가 그런지는 {@link #unprintable}이 알려 준다.
 */
public final class PdfBook {

    private static final Color INK = new Color(0x1A, 0x12, 0x08);
    private static final Color INK_SOFT = new Color(0x4A, 0x30, 0x20);
    private static final Color MUTED = new Color(0x8A, 0x76, 0x60);
    private static final Color ACCENT = new Color(0xB8, 0x57, 0x1A);
    private static final DateTimeFormatter KOREAN_DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일");

    /** 한국어는 어절(띄어쓰기) 단위로 줄을 바꾼다. 글자 단위로 끊으면 낱말이 쪼개져 읽기 어렵다. */
    private static final SplitCharacter BY_WORD = (int start, int current, int end, char[] cc, PdfChunk[] ck) -> {
        char c = cc[current];
        return c == ' ' || c == '\t' || c == '-' || c == '/';
    };

    /** 사람이 한 글자로 보는 덩어리. 이모지는 부호 여러 개가 한 글자다(👍🏽, 👨‍👩‍👧). */
    private static final Pattern GRAPHEME = Pattern.compile("\\X");

    private PdfBook() {
    }

    public static byte[] write(Manuscript manuscript) {
        Rendered first = render(manuscript, Map.of());
        return render(manuscript, first.startPages()).bytes();
    }

    public static String fileName(Manuscript manuscript) {
        return EpubWriter.fileName(manuscript).replaceAll("\\.epub$", "") + " (A5 인쇄용).pdf";
    }

    /**
     * 이 원고에서 PDF에 제대로 찍히지 않는 글자. 인쇄용 글꼴 두 벌 어디에도 없어서, PDF에서는 빠지거나(이모지 등)
     * 악센트가 떨어진 채 찍힌다(Ž → Z). EPUB에는 그대로 실린다.
     * 원고에 처음 나온 순서대로, 같은 글자는 한 번만 돌려준다.
     */
    public static List<String> unprintable(Manuscript manuscript) {
        BaseFont main = Holder.REGULAR; // 굵은 나눔명조도 가진 글자가 같다
        Set<String> lost = new LinkedHashSet<>();
        for (String raw : texts(manuscript)) {
            String text = Normalizer.normalize(raw, Normalizer.Form.NFC);
            if (text.codePoints().allMatch(codePoint -> printable(codePoint, main))) {
                continue;
            }
            Matcher letters = GRAPHEME.matcher(text);
            while (letters.find()) {
                if (!letters.group().codePoints().allMatch(codePoint -> printable(codePoint, main))) {
                    lost.add(letters.group());
                }
            }
        }
        return List.copyOf(lost);
    }

    /** PDF에 찍는 원고의 글 전부. 고정 문구(차례, 지은이 등)는 한글이라 넣지 않는다. */
    private static List<String> texts(Manuscript manuscript) {
        List<String> texts = new ArrayList<>(List.of(manuscript.title(), manuscript.readLine()));
        if (manuscript.hasIntroduction()) {
            texts.add(manuscript.introduction());
        }
        texts.addAll(manuscript.prompts());
        for (Manuscript.Piece piece : manuscript.pieces()) {
            texts.addAll(List.of(piece.byline(), piece.title()));
            if (piece.hasQuote()) {
                texts.addAll(List.of(piece.quote(), manuscript.citation()));
            }
            texts.add(piece.body());
        }
        for (Manuscript.TalkDay day : manuscript.talks()) {
            texts.add(day.day());
            for (Manuscript.TalkLine line : day.lines()) {
                texts.addAll(List.of(line.speaker(), line.body()));
            }
        }
        if (manuscript.hasAppendix()) {
            texts.add(manuscript.appendix());
        }
        return texts;
    }

    private static Rendered render(Manuscript manuscript, Map<Integer, Integer> knownStartPages) {
        Fonts fonts = Fonts.load();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A5, 54, 48, 60, 64);
        Map<Integer, Integer> startPages = new HashMap<>();
        try {
            PdfWriter writer = PdfWriter.getInstance(document, bytes);
            writer.setPageEvent(new PageNumbers(fonts.small));
            document.addTitle(manuscript.title());
            document.addAuthor(String.join(", ", manuscript.bylines()));
            document.addSubject(manuscript.readLine());
            document.addCreator("덕후감");
            document.open();

            titlePage(document, manuscript, fonts);
            if (manuscript.hasFrontMatter()) {
                document.newPage();
                frontMatter(document, manuscript, fonts);
            }
            document.newPage();
            contents(document, manuscript, fonts, knownStartPages);
            for (Manuscript.Piece piece : manuscript.pieces()) {
                document.newPage();
                startPages.put(piece.number(), writer.getPageNumber());
                piece(document, manuscript, piece, fonts);
            }
            if (manuscript.hasTalks()) {
                document.newPage();
                talks(document, manuscript, fonts);
            }
            if (manuscript.hasAppendix()) {
                document.newPage();
                heading(document, "부록", fonts);
                body(document, manuscript.appendix(), fonts);
            }
            document.newPage();
            colophon(document, manuscript, fonts);
            document.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("PDF를 만들지 못했어요.", e);
        }
        return new Rendered(bytes.toByteArray(), startPages);
    }

    private static void titlePage(Document document, Manuscript manuscript, Fonts fonts) {
        Paragraph kicker = paragraph("독후감 문집", fonts.kicker, Element.ALIGN_CENTER);
        kicker.setSpacingBefore(150);
        document.add(kicker);
        Paragraph title = paragraph(manuscript.title(), fonts.title, Element.ALIGN_CENTER);
        // 줄 간격을 표제 글자 크기에 맞춘다. 비율로만 주면 문단의 기본 크기(12pt)로 계산돼,
        // 긴 제목이 두 줄로 넘어갈 때 줄이 겹쳤다. 첫 줄의 자리는 전과 같게 앞 여백을 그만큼 줄인다.
        float titleLeading = fonts.title.getSize() * 1.35f;
        title.setLeading(titleLeading);
        title.setSpacingBefore(14 - (titleLeading - Font.DEFAULTSIZE * 1.35f));
        document.add(title);
        Paragraph source = paragraph(manuscript.readLine(), fonts.soft, Element.ALIGN_CENTER);
        source.setSpacingBefore(18);
        document.add(source);
        Paragraph count = paragraph(manuscript.pieces().size() + "명이 쓴 독후감", fonts.small, Element.ALIGN_CENTER);
        count.setSpacingBefore(90);
        document.add(count);
    }

    /** 함께 나눈 이야기: 날짜를 작은 머리글로, 말은 "이름  말" 한 단락씩. */
    private static void talks(Document document, Manuscript manuscript, Fonts fonts) {
        heading(document, "함께 나눈 이야기", fonts);
        Paragraph note = paragraph("모임방에서 서로 책갈피를 남긴 말을 모았어요.", fonts.small, Element.ALIGN_LEFT);
        note.setSpacingAfter(14);
        document.add(note);
        for (Manuscript.TalkDay day : manuscript.talks()) {
            Paragraph label = paragraph(day.day(), fonts.kicker, Element.ALIGN_LEFT);
            label.setSpacingBefore(12);
            label.setSpacingAfter(8);
            document.add(label);
            for (Manuscript.TalkLine line : day.lines()) {
                Paragraph talk = new Paragraph();
                add(talk, line.speaker() + "   ", fonts.small);
                add(talk, line.body(), fonts.body);
                talk.setLeading(0, 1.6f);
                talk.setSpacingAfter(7);
                document.add(talk);
            }
        }
    }

    private static void frontMatter(Document document, Manuscript manuscript, Fonts fonts) {
        if (manuscript.hasIntroduction()) {
            heading(document, "도서 소개", fonts);
            body(document, manuscript.introduction(), fonts);
        }
        if (manuscript.hasPrompts()) {
            Paragraph label = paragraph("이 문집이 함께 붙든 질문", fonts.kicker, Element.ALIGN_LEFT);
            label.setSpacingBefore(manuscript.hasIntroduction() ? 26 : 0);
            label.setSpacingAfter(10);
            document.add(label);
            int number = 1;
            for (String prompt : manuscript.prompts()) {
                Paragraph line = paragraph(number++ + ".  " + prompt, fonts.body, Element.ALIGN_LEFT);
                line.setIndentationLeft(10);
                line.setLeading(0, 1.6f);
                line.setSpacingAfter(6);
                document.add(line);
            }
        }
    }

    private static void contents(Document document, Manuscript manuscript, Fonts fonts, Map<Integer, Integer> pages) {
        heading(document, "차례", fonts);
        for (Manuscript.Piece piece : manuscript.pieces()) {
            Paragraph byline = paragraph(piece.byline(), fonts.small, Element.ALIGN_LEFT);
            byline.setSpacingBefore(8);
            document.add(byline);
            Paragraph entry = new Paragraph();
            entry.setLeading(0, 1.4f);
            add(entry, piece.title(), fonts.bodyBold);
            entry.add(new Chunk(new DottedLineSeparator()));
            Integer page = pages.get(piece.number());
            entry.add(new Chunk(page == null ? "000" : String.valueOf(page), fonts.body));
            document.add(entry);
        }
    }

    private static void piece(Document document, Manuscript manuscript, Manuscript.Piece piece, Fonts fonts) {
        Paragraph byline = paragraph(piece.byline(), fonts.kicker, Element.ALIGN_LEFT);
        byline.setSpacingBefore(24);
        document.add(byline);
        Paragraph title = paragraph(piece.title(), fonts.heading, Element.ALIGN_LEFT);
        title.setLeading(0, 1.35f);
        title.setSpacingBefore(4);
        title.setSpacingAfter(22);
        document.add(title);
        if (piece.hasQuote()) {
            Paragraph quote = paragraph(piece.quote(), fonts.quote, Element.ALIGN_LEFT);
            quote.setIndentationLeft(14);
            quote.setIndentationRight(8);
            quote.setLeading(0, 1.65f);
            document.add(quote);
            Paragraph citation = paragraph("— " + manuscript.citation(), fonts.small, Element.ALIGN_RIGHT);
            citation.setIndentationRight(8);
            citation.setSpacingBefore(4);
            citation.setSpacingAfter(20);
            document.add(citation);
        }
        body(document, piece.body(), fonts);
    }

    private static void colophon(Document document, Manuscript manuscript, Fonts fonts) {
        heading(document, "지은이", fonts);
        for (String byline : manuscript.bylines()) {
            Paragraph name = paragraph(byline, fonts.body, Element.ALIGN_LEFT);
            name.setLeading(0, 1.6f);
            document.add(name);
        }
        Paragraph closed = paragraph(manuscript.closedOn().format(KOREAN_DATE) + " 엮음", fonts.soft, Element.ALIGN_LEFT);
        closed.setSpacingBefore(24);
        document.add(closed);
        Paragraph note = paragraph("이 책은 " + manuscript.readLine() + " 쓴 독후감을 모은 것입니다. "
                + "본문의 인용은 원서에서 가져왔으며, 원서의 저작권은 저작권자에게 있습니다. "
                + "각 독후감의 저작권은 쓴 사람에게 있습니다.", fonts.small, Element.ALIGN_LEFT);
        note.setSpacingBefore(14);
        note.setLeading(0, 1.6f);
        document.add(note);
    }

    private static void heading(Document document, String text, Fonts fonts) {
        Paragraph heading = paragraph(text, fonts.heading, Element.ALIGN_LEFT);
        heading.setSpacingBefore(24);
        heading.setSpacingAfter(18);
        document.add(heading);
    }

    /** 빈 줄로 문단을 나누고, 첫 줄을 들여 쓰고, 양쪽 맞춤으로 짠다. */
    private static void body(Document document, String text, Fonts fonts) {
        for (String block : EpubWriter.paragraphs(text)) {
            Paragraph paragraph = paragraph(block, fonts.body, Element.ALIGN_JUSTIFIED);
            paragraph.setFirstLineIndent(10);
            paragraph.setLeading(0, 1.75f);
            paragraph.setSpacingAfter(7);
            document.add(paragraph);
        }
    }

    private static Paragraph paragraph(String text, Font font, int alignment) {
        Paragraph paragraph = new Paragraph();
        add(paragraph, text, font);
        paragraph.setAlignment(alignment);
        return paragraph;
    }

    /** 글을 찍을 수 있는 글꼴별 조각으로 나눠 담는다. 원고의 글은 모두 여기를 거친다. */
    private static void add(Phrase line, String text, Font font) {
        for (Run run : runs(text, font.getBaseFont())) {
            Chunk chunk = new Chunk(run.text(), run.fallback() ? Fallback.like(font) : font);
            chunk.setSplitCharacter(BY_WORD);
            line.add(chunk);
        }
    }

    /**
     * 글자마다 찍을 글꼴을 고른다. 나눔명조에 있으면 나눔명조, 없으면 본명조.
     * OpenPDF는 글꼴에 없는 글자를 말없이 건너뛰기 때문에, 두 글꼴에 다 없는 글자는 여기서 바꾸거나 뺀다.
     */
    private static List<Run> runs(String raw, BaseFont main) {
        String text = Normalizer.normalize(raw, Normalizer.Form.NFC); // 풀어쓴 한글 자모나 e+´ 를 한 글자로
        if (text.codePoints().allMatch(codePoint -> has(main, codePoint))) {
            return List.of(new Run(text, false)); // 한글만 있는 글은 늘 여기서 끝난다
        }
        StringBuilder printed = new StringBuilder(text.length());
        BitSet fallback = new BitSet();
        text.codePoints().forEach(codePoint -> {
            if (has(main, codePoint)) {
                printed.appendCodePoint(codePoint);
                return;
            }
            String shown = substitute(codePoint, main);
            if (shown == null) {
                shown = bare(codePoint, main); // 제대로는 못 찍는 글자. unprintable이 알려 준다.
            }
            shown.codePoints().forEach(each -> {
                int from = printed.length();
                printed.appendCodePoint(each);
                fallback.set(from, printed.length(), !has(main, each));
            });
        });
        keepTogether(printed, fallback);
        List<Run> runs = new ArrayList<>();
        for (int from = 0; from < printed.length(); ) {
            boolean inFallback = fallback.get(from);
            int to = inFallback ? fallback.nextClearBit(from) : fallback.nextSetBit(from);
            to = to < 0 || to > printed.length() ? printed.length() : to;
            runs.add(new Run(printed.substring(from, to), inFallback));
            from = to;
        }
        return runs;
    }

    /** 이 글꼴로 그대로 찍는 글자인가. 줄바꿈은 글자가 아니지만 OpenPDF가 줄을 바꾸는 데 쓰므로 그대로 둔다. */
    private static boolean has(BaseFont font, int codePoint) {
        return codePoint == '\n' || codePoint == '\r' || font.charExists(codePoint);
    }

    /**
     * 나눔명조에 없는 글자를 무엇으로 찍을지. 본명조에 있으면 그대로, 탭과 낯선 공백은 공백으로,
     * 그 밖에는 뜻이 같은 호환 글자로 풀어 본다(H₂O → H2O, ⅓ → 1/3). NFKD는 한글 음절까지 자모로 풀어 버려서 NFKC를 쓴다.
     * 빈 문자열이면 원래 보이지 않는 글자라 그냥 빼면 되고, null이면 제대로 찍을 방법이 없다.
     */
    private static String substitute(int codePoint, BaseFont main) {
        String itself = Character.toString(codePoint);
        if (codePoint == '\t') {
            return " ";
        }
        if (invisible(codePoint)) {
            return "";
        }
        if (mark(codePoint)) {
            return null; // 앞 글자와 합쳐지지 않고 남은 결합 부호(x̌). 본명조에 있어도 제자리에 얹지 못한다.
        }
        if (Fallback.FONT.charExists(codePoint)) {
            return itself;
        }
        if (Character.isSpaceChar(codePoint)) {
            return " ";
        }
        String unfolded = Normalizer.normalize(itself, Normalizer.Form.NFKC).replace('\u2044', '/'); // 분수의 빗금
        return !unfolded.equals(itself) && shows(unfolded, main) ? unfolded : null;
    }

    /**
     * 제대로 찍을 수 없는 글자의 차선. 악센트 붙은 로마자는 악센트를 떼고 찍는다(Ž → Z).
     * OpenPDF는 결합 부호를 글자 위에 얹지 못하고 옆에 찍어서, 부호는 버린다. 그것도 안 되면(이모지 등) 빈 문자열, 곧 뺀다.
     */
    private static String bare(int codePoint, BaseFont main) {
        StringBuilder base = new StringBuilder();
        Normalizer.normalize(Character.toString(codePoint), Normalizer.Form.NFKD).codePoints()
                .filter(each -> !mark(each)).forEach(base::appendCodePoint);
        return shows(base.toString(), main) ? base.toString() : "";
    }

    private static boolean shows(String text, BaseFont main) {
        return text.codePoints().allMatch(each -> has(main, each) || Fallback.FONT.charExists(each));
    }

    private static boolean printable(int codePoint, BaseFont main) {
        return has(main, codePoint) || substitute(codePoint, main) != null;
    }

    /** 앞 글자에 얹히는 결합 부호. */
    private static boolean mark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    /** 폭 없는 이음표, 이모지 뒤의 모양 선택 부호, 제어 문자처럼 화면에도 보이지 않는 것. 빠져도 알릴 일이 없다. */
    private static boolean invisible(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.FORMAT || type == Character.CONTROL || type == Character.SURROGATE
                || (codePoint >= 0xFE00 && codePoint <= 0xFE0F) || (codePoint >= 0xE0100 && codePoint <= 0xE01EF);
    }

    /**
     * 글꼴이 바뀌는 자리는 줄이 바뀔 수 있는 자리가 된다(OpenPDF는 조각 사이를 언제든 끊는다).
     * 그래서 떨어지면 안 되는 이웃 글자는 본명조 조각에 함께 넣는다. 본명조에도 있는 글자일 때만.
     * 예: 논어(論語)는 → 논어 | (論語) | 는. García는 í만이 아니라 낱말을 통째로. 25℃는 숫자까지.
     */
    private static void keepTogether(StringBuilder text, BitSet fallback) {
        for (int at = 0; at < text.length(); ) { // 뒤로 넓힌다: 닫는 괄호, 문장부호, 낱말의 나머지
            int current = text.codePointAt(at);
            int next = at + Character.charCount(current);
            if (at > 0 && fallback.get(at - 1) && !fallback.get(at)
                    && inseparable(text.codePointBefore(at), current) && Fallback.FONT.charExists(current)) {
                fallback.set(at, next);
            }
            at = next;
        }
        for (int at = text.length(); at > 0; ) { // 앞으로 넓힌다: 여는 괄호, 낱말의 앞부분
            int current = text.codePointBefore(at);
            int start = at - Character.charCount(current);
            if (at < text.length() && fallback.get(at) && !fallback.get(start)
                    && inseparable(current, text.codePointAt(at)) && Fallback.FONT.charExists(current)) {
                fallback.set(start, at);
            }
            at = start;
        }
    }

    /** 두 글자 사이에서 줄이 바뀌면 안 되나. 한글과 한자 사이는 바뀌어도 된다. */
    private static boolean inseparable(int before, int after) {
        return opens(before) || closes(after) || (inWord(before) && inWord(after));
    }

    /** 여는 괄호와 따옴표. 줄 끝에 혼자 남으면 안 된다. 곧은 따옴표(" ')는 여닫는 모양이 같아 양쪽에 다 넣는다. */
    private static boolean opens(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.START_PUNCTUATION || type == Character.INITIAL_QUOTE_PUNCTUATION
                || codePoint == '"' || codePoint == '\'';
    }

    /** 닫는 괄호와 따옴표, 쉼표·마침표 같은 문장부호. 줄 첫머리에 오면 안 된다. */
    private static boolean closes(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.END_PUNCTUATION || type == Character.FINAL_QUOTE_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION;
    }

    /** 낱말 중간에서 끊지 않는 글자: 로마자·키릴·그리스 문자와 숫자, 거기 붙는 기호(25℃, 170㎝). 한글·한자·가나는 아니다. */
    private static boolean inWord(int codePoint) {
        int type = Character.getType(codePoint);
        if (type == Character.OTHER_SYMBOL || type == Character.MATH_SYMBOL || type == Character.CURRENCY_SYMBOL) {
            return true;
        }
        if (!Character.isLetterOrDigit(codePoint)) {
            return false;
        }
        return switch (Character.UnicodeScript.of(codePoint)) {
            case HANGUL, HAN, HIRAGANA, KATAKANA -> false;
            default -> true;
        };
    }

    /** 한 글꼴로 이어 찍는 조각. fallback이면 본명조. */
    private record Run(String text, boolean fallback) {
    }

    private record Rendered(byte[] bytes, Map<Integer, Integer> startPages) {
    }

    /** 표제지(1쪽)를 뺀 모든 쪽 아래에 쪽번호를 넣는다. */
    private static final class PageNumbers extends PdfPageEventHelper {

        private final Font font;

        PageNumbers(Font font) {
            this.font = font;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            int page = writer.getPageNumber();
            if (page <= 1) {
                return;
            }
            float x = (document.left() + document.right()) / 2;
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_CENTER,
                    new Phrase(String.valueOf(page), font), x, document.bottom() - 28, 0);
        }
    }

    /** 나눔명조(OFL)를 문서에 묻는다. 쓰인 글자만 들어가도록 부분 임베드된다. 본명조도 마찬가지다. */
    private record Fonts(Font body, Font bodyBold, Font soft, Font quote, Font small, Font kicker, Font heading,
                         Font title) {

        static Fonts load() {
            BaseFont regular = Holder.REGULAR;
            BaseFont bold = Holder.BOLD;
            return new Fonts(
                    new Font(regular, 9.6f, Font.NORMAL, INK),
                    new Font(bold, 9.6f, Font.NORMAL, INK),
                    new Font(regular, 10.5f, Font.NORMAL, INK_SOFT),
                    new Font(regular, 9.2f, Font.NORMAL, INK_SOFT),
                    new Font(regular, 7.8f, Font.NORMAL, MUTED),
                    new Font(bold, 8.2f, Font.NORMAL, ACCENT),
                    new Font(bold, 15f, Font.NORMAL, INK),
                    new Font(bold, 22f, Font.NORMAL, INK));
        }
    }

    private static final class Holder {

        static final BaseFont REGULAR = font("NanumMyeongjo-Regular.ttf", BaseFont.CACHED);
        static final BaseFont BOLD = font("NanumMyeongjo-Bold.ttf", BaseFont.CACHED);

        private static BaseFont font(String file, boolean cached) {
            return font(file, read(file), cached);
        }

        private static byte[] read(String file) {
            try (InputStream in = PdfBook.class.getResourceAsStream("/fonts/" + file)) {
                if (in == null) {
                    throw new IllegalStateException("글꼴을 찾을 수 없어요: " + file);
                }
                return in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static BaseFont font(String file, byte[] bytes, boolean cached) {
            try {
                return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, cached, bytes, null);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (DocumentException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * 본명조(Noto Serif KR, OFL). 나눔명조에 없는 글자가 처음 나올 때 한 번만 읽는다.
     * 한글만 있는 원고는 이 글꼴을 읽지도 묻지도 않는다. 굵은 글씨 자리에서도 보통 굵기로 찍는다.
     */
    private static final class Fallback {

        private static final String FILE = "NotoSerifKR-Regular.otf";
        private static final int CFF = 0x43464620; // 표 이름 "CFF "

        /** OpenPDF의 글꼴 캐시는 파일 이름으로 찾는다. 손보지 않은 본명조가 대신 나오지 않게 캐시를 거치지 않는다. */
        static final BaseFont FONT = Holder.font(FILE, cidsNumberedByGlyph(Holder.read(FILE)), BaseFont.NOT_CACHED);

        static Font like(Font font) {
            return new Font(FONT, font.getSize(), Font.NORMAL, font.getColor());
        }

        /**
         * 본명조는 CID 글꼴인데, 전체 본명조에서 한국어에 쓰는 글리프만 덜어 낸 파일이라 CID와 글리프 번호가 어긋난다
         * (한자와 한글 대부분). OpenPDF는 본문에 글리프 번호를 적고, 뷰어와 인쇄기는 그 수를 CID로 읽어 글꼴 안의 표(charset)에서
         * 글리프를 찾는다. 그대로 묻으면 글자를 긁어 보면 멀쩡한데 화면과 종이에는 빈칸이나 엉뚱한 글자가 찍힌다.
         * 그래서 읽어 들인 바이트에서 그 표를 "CID = 글리프 번호"인 구간 하나로 바꿔 둔다. 글꼴 파일은 그대로다.
         */
        static byte[] cidsNumberedByGlyph(byte[] otf) {
            ByteBuffer file = ByteBuffer.wrap(otf);
            int tables = Short.toUnsignedInt(file.getShort(4));
            for (int record = 12; record < 12 + 16 * tables; record += 16) {
                if (file.getInt(record) != CFF) {
                    continue;
                }
                int start = file.getInt(record + 8);
                Layout cff = new Layout(Arrays.copyOfRange(otf, start, start + file.getInt(record + 12)));
                int glyphs = Short.toUnsignedInt(file.getShort(start + cff.charStrings()));
                if (!cff.cidKeyed() || cff.charset() <= 2 || glyphs < 258) {
                    throw new IllegalStateException("CID 표를 바꿀 수 없는 글꼴이에요: " + FILE);
                }
                // charset 형식 2: 첫 CID가 1이고 그 뒤로 (글리프 수 - 2)개가 이어지는 구간 하나, 5바이트. 0번(.notdef)은 표에 없다.
                // 글리프가 258개 이상이면 원래 표는 어떤 형식이든 5바이트보다 짧지 않아서(본명조는 구간이 수백 개) 뒤의 다른 표를 덮지 않는다.
                // 표의 남은 뒷부분은 읽히지 않는다.
                file.position(start + cff.charset()).put((byte) 2).putShort((short) 1).putShort((short) (glyphs - 2));
                return otf;
            }
            throw new IllegalStateException("CFF 글꼴이 아니에요: " + FILE);
        }

        /** OpenPDF가 글꼴을 덜어 낼 때 쓰는 것과 같은 해석기로 CFF 안의 자리를 찾는다. */
        private static final class Layout extends CFFFont {

            Layout(byte[] cff) {
                super(new RandomAccessFileOrArray(cff));
            }

            boolean cidKeyed() {
                return fonts[0].isCID;
            }

            int charset() {
                return fonts[0].charsetOffset;
            }

            int charStrings() {
                return fonts[0].charstringsOffset;
            }
        }
    }
}
