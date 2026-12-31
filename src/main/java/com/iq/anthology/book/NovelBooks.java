package com.iq.anthology.book;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.NovelService;
import com.iq.anthology.novel.NovelService.Reading;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** 완결한 소설을 책(EPUB·PDF)으로 찍는다. 문집 참여자만 받는다. 조판은 트랜잭션 밖에서 한다. */
@Service
public class NovelBooks {

    private final NovelService novelService;
    private final Press press = new Press();

    public NovelBooks(NovelService novelService) {
        this.novelService = novelService;
    }

    public BookService.Book epub(String code, String token, Long novelId) {
        Manuscript manuscript = manuscript(code, token, novelId);
        return new BookService.Book(EpubWriter.fileName(manuscript),
                press.print(code + ":novel:" + novelId + ".epub", manuscript, EpubWriter::write),
                "application/epub+zip");
    }

    public BookService.Book pdf(String code, String token, Long novelId) {
        Manuscript manuscript = manuscript(code, token, novelId);
        return new BookService.Book(PdfBook.fileName(manuscript),
                press.print(code + ":novel:" + novelId + ".pdf", manuscript, PdfBook::write), "application/pdf");
    }

    /** PDF에 제대로 찍히지 않는 글자(이모지 등). 내려받기 전에 알려 준다. */
    public List<String> pdfUnprintable(Reading reading) {
        return reading.novel().isFinished() ? PdfBook.unprintable(manuscriptOf(reading)) : List.of();
    }

    private Manuscript manuscript(String code, String token, Long novelId) {
        return manuscriptOf(novelService.read(code, token, novelId));
    }

    private Manuscript manuscriptOf(Reading reading) {
        return ManuscriptFactory.novel(reading.novel(), reading.anthology().code(),
                authorsOf(reading.anthology(), reading.novel()), novelService.castOf(reading.novel()));
    }

    /** 시작한 사람, 짝 순서로. */
    static List<String> authorsOf(Anthology anthology, Novel novel) {
        List<String> authors = new ArrayList<>();
        for (Long id : new Long[]{novel.starterId(), novel.partnerId()}) {
            if (id == null) {
                continue;
            }
            anthology.contributors().stream().filter(each -> each.id().equals(id)).findFirst()
                    .map(Contributor::byline).ifPresent(authors::add);
        }
        return authors;
    }
}
