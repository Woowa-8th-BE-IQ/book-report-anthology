package com.iq.anthology.book;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.essay.Essay;
import com.iq.anthology.essay.Shelf;
import com.iq.anthology.novel.Cast;
import com.iq.anthology.novel.Character;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.support.DomainException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 마감한 문집으로 원고를 엮는다. 글은 고치지 않고 순서와 출처만 정리한다. */
public final class ManuscriptFactory {

    private ManuscriptFactory() {
    }

    public static Manuscript compose(Shelf shelf) {
        return compose(shelf, List.of());
    }

    /** talks: 모임방에서 책갈피를 받아 책에 싣는 말(날짜별). */
    public static Manuscript compose(Shelf shelf, List<Manuscript.TalkDay> talks) {
        Anthology anthology = shelf.anthology();
        if (!anthology.isClosed()) {
            throw DomainException.rule("마감한 문집만 책으로 만들 수 있어요.");
        }
        List<Manuscript.Piece> pieces = new ArrayList<>();
        for (Essay essay : shelf.submitted()) {
            if (essay.includedInBook()) {
                pieces.add(new Manuscript.Piece(pieces.size() + 1, essay.title(),
                        shelf.writerOf(essay).byline(), essay.quote(), essay.body()));
            }
        }
        if (pieces.isEmpty()) {
            throw DomainException.rule("책에 넣을 독후감이 하나도 없어요. 최소 한 편은 넣어 주세요.");
        }
        return new Manuscript(identifierOf(anthology), anthology.title(), anthology.citation(),
                anthology.readLine(), anthology.introduction(), anthology.closedAt().toLocalDate(), pieces,
                anthology.prompts(), anthology.appendix(), talks);
    }

    /**
     * 둘이 번갈아 쓴 소설을 한 권으로. 대목을 이어 붙여 한 편으로 싣고, 지은이 쪽에 두 사람을 적는다.
     *
     * @param authors 쓴 순서대로 두 사람의 이름
     */
    public static Manuscript novel(Novel novel, String code, List<String> authors) {
        return novel(novel, code, authors, null);
    }

    /**
     * 인물 수첩이 있으면 책 앞에 등장인물을 소개한다. 이름·한 줄 소개·성격만 싣고,
     * 원하는 것과 두려워하는 것은 싣지 않는다(읽기 전에 속을 알려 주지 않는다).
     */
    public static Manuscript novel(Novel novel, String code, List<String> authors, Cast cast) {
        if (!novel.isFinished()) {
            throw DomainException.rule("완결한 소설만 책으로 받을 수 있어요.");
        }
        String together = String.join(" · ", authors);
        UUID uuid = UUID.nameUUIDFromBytes(("novel:" + code + ":" + novel.id()).getBytes(StandardCharsets.UTF_8));
        Manuscript.Edition edition = new Manuscript.Edition(authors, novel.passages().size() + "대목을 주고받았습니다",
                together + ", 둘이 번갈아 쓴 소설",
                "이 책은 두 사람이 한 대목씩 번갈아 쓴 소설입니다. 저작권은 쓴 사람들에게 있습니다.", "등장인물");
        return new Manuscript("urn:uuid:" + uuid, novel.title(), together, "둘이 번갈아 쓴 소설", peopleOf(cast),
                novel.finishedAt().toLocalDate(),
                List.of(new Manuscript.Piece(1, novel.title(), together, null, novel.text())),
                List.of(), null, List.of(), edition);
    }

    /** 등장인물 소개: 한 사람에 한 줄. 인물이 없으면 null(소개 쪽을 만들지 않는다). */
    private static String peopleOf(Cast cast) {
        if (cast == null || cast.isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        for (Character person : cast.characters()) {
            StringBuilder line = new StringBuilder(person.name());
            if (person.summary() != null) {
                line.append(" — ").append(person.summary());
            }
            if (!person.traits().isEmpty()) {
                line.append(" (").append(String.join(", ", person.traits())).append(")");
            }
            lines.add(line.toString());
        }
        return String.join("\n", lines);
    }

    /** 같은 문집은 다시 내려받아도 같은 식별자를 갖는다. */
    private static String identifierOf(Anthology anthology) {
        UUID uuid = UUID.nameUUIDFromBytes(("anthology:" + anthology.code()).getBytes(StandardCharsets.UTF_8));
        return "urn:uuid:" + uuid;
    }
}
