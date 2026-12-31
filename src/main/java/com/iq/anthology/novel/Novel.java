package com.iq.anthology.novel;

import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.Texts;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 둘이 번갈아 쓰는 소설. 문집 안에서 두 사람이 한 대목씩 주고받는다.
 *
 * <ul>
 *   <li>쓰는 사람은 둘뿐이다. 시작한 사람과 짝. 짝은 시작할 때 정하거나, 비워 두면 처음 이어 쓰는 사람이 된다.</li>
 *   <li>엄격히 번갈아 쓴다. 내가 쓴 다음에는 상대가 쓸 때까지 쓸 수 없다.</li>
 *   <li>방금 쓴 대목은 상대가 잇기 전까지 고칠 수 있다.</li>
 *   <li>끝은 둘 다 동의해야 난다. 한 사람이 끝내자고 하면 상대가 받아들이거나, 더 써서 물린다.</li>
 *   <li>완결한 소설은 다시 열지 않는다. 다른 참여자는 읽기만 한다.</li>
 * </ul>
 */
public class Novel {

    public static final int TITLE_MAX = 60;
    /** 끝내려면 적어도 둘이 한 번씩은 써야 한다. */
    public static final int MIN_PASSAGES_TO_END = 2;

    private Long id;
    private final Long anthologyId;
    private final String title;
    private final Long starterId;
    private Long partnerId;
    private NovelStatus status;
    private Long endProposedBy;
    private final LocalDateTime createdAt;
    private LocalDateTime finishedAt;
    private final List<Passage> passages;

    public Novel(Long id, Long anthologyId, String title, Long starterId, Long partnerId, NovelStatus status,
                 Long endProposedBy, LocalDateTime createdAt, LocalDateTime finishedAt, List<Passage> passages) {
        this.id = id;
        this.anthologyId = Objects.requireNonNull(anthologyId);
        this.title = Objects.requireNonNull(title);
        this.starterId = Objects.requireNonNull(starterId);
        this.partnerId = partnerId;
        this.status = Objects.requireNonNull(status);
        this.endProposedBy = endProposedBy;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.finishedAt = finishedAt;
        this.passages = new ArrayList<>(passages);
    }

    /** 첫 대목과 함께 시작한다. partner가 null이면 처음 이어 쓰는 사람이 짝이 된다. */
    public static Novel begin(Long anthologyId, String title, Contributor starter, Contributor partner,
                              String firstPassage, LocalDateTime now) {
        if (partner != null && partner.id().equals(starter.id())) {
            throw DomainException.rule("혼자서는 번갈아 쓸 수 없어요. 함께 쓸 사람을 골라 주세요.");
        }
        Novel novel = new Novel(null, anthologyId, Texts.required(title, "제목", 1, TITLE_MAX), starter.id(),
                partner == null ? null : partner.id(), NovelStatus.WRITING, null, now, null, List.of());
        novel.passages.add(Passage.write(1, starter.id(), firstPassage, now));
        return novel;
    }

    /** 한 대목을 잇는다. 끝내자는 말이 걸려 있었다면 더 쓰는 것으로 물린다. */
    public Passage continueWith(Contributor writer, String body, LocalDateTime now) {
        requireWriting("완결한 소설이에요. 더 이을 수 없어요.");
        if (partnerId == null && !writer.id().equals(starterId)) {
            partnerId = writer.id(); // 처음 이어 쓰는 사람이 짝이 된다
        }
        requireWriter(writer);
        if (last().isWrittenBy(writer.id())) {
            throw DomainException.rule("상대가 이어 쓸 차례예요. 방금 쓴 대목은 고칠 수 있어요.");
        }
        Passage passage = Passage.write(passages.size() + 1, writer.id(), body, now);
        passages.add(passage);
        endProposedBy = null;
        return passage;
    }

    /** 방금 쓴 대목을 고친다. 상대가 이은 뒤에는 고칠 수 없다. */
    public Passage revise(Contributor writer, Long passageId, String body) {
        requireWriting("완결한 소설은 고칠 수 없어요.");
        Passage last = last();
        if (!Objects.equals(last.id(), passageId)) {
            throw DomainException.rule("상대가 이어 쓴 뒤에는 고칠 수 없어요.");
        }
        if (!last.isWrittenBy(writer.id())) {
            throw DomainException.forbidden("내가 쓴 대목만 고칠 수 있어요.");
        }
        last.rewrite(body);
        return last;
    }

    /**
     * 여기서 끝내자고 한다. 상대가 이미 그렇게 말했다면 완결이다.
     *
     * @return 완결됐으면 true
     */
    public boolean proposeEnd(Contributor writer, LocalDateTime now) {
        requireWriting("이미 완결한 소설이에요.");
        requireWriter(writer);
        if (partnerId == null || passages.size() < MIN_PASSAGES_TO_END) {
            throw DomainException.rule("둘이 한 번씩은 쓴 뒤에 끝낼 수 있어요.");
        }
        if (endProposedBy == null) {
            endProposedBy = writer.id();
            return false;
        }
        if (endProposedBy.equals(writer.id())) {
            throw DomainException.rule("이미 끝내자고 했어요. 상대의 답을 기다리는 중이에요.");
        }
        status = NovelStatus.FINISHED;
        finishedAt = now;
        endProposedBy = null;
        return true;
    }

    /** 끝내자는 말을 거둔다(말한 사람이 거두거나, 상대가 더 쓰자고 한다). */
    public void keepWriting(Contributor writer) {
        requireWriting("이미 완결한 소설이에요.");
        requireWriter(writer);
        endProposedBy = null;
    }

    /** 다음에 쓸 사람. 짝이 아직 없고 짝이 쓸 차례면 비어 있다(시작한 사람 말고 누구든 이을 수 있다). */
    public Optional<Long> nextWriterId() {
        if (isFinished()) {
            return Optional.empty();
        }
        return last().isWrittenBy(starterId) ? Optional.ofNullable(partnerId) : Optional.of(starterId);
    }

    /** 이 사람이 지금 이어 쓸 수 있는가. */
    public boolean canContinue(Contributor contributor) {
        if (isFinished() || last().isWrittenBy(contributor.id())) {
            return false;
        }
        return isWriter(contributor.id()) || partnerId == null;
    }

    /** 이 사람이 방금 쓴 대목을 고칠 수 있는가. */
    public boolean canRevise(Contributor contributor) {
        return !isFinished() && last().isWrittenBy(contributor.id());
    }

    /**
     * 이 사람이 뭔가 할 차례인가: 이어 쓸 차례이거나, 상대가 끝내자고 해서 답할 차례.
     * 짝이 아직 없는 소설을 구경꾼이 이을 수 있는 것은 차례로 치지 않는다(쓰는 두 사람에게만 알린다).
     */
    public boolean awaits(Contributor contributor) {
        if (isFinished() || !isWriter(contributor.id())) {
            return false;
        }
        return !last().isWrittenBy(contributor.id())
                || (endProposedBy != null && !endProposedBy.equals(contributor.id()));
    }

    /** 소설의 지금 모습을 한 줄로. 대목 수, 마지막 대목의 길이, 끝내자는 말, 완결 여부가 달라지면 달라진다. */
    public String mark() {
        return passages.size() + ":" + last().body().length() + ":" + endProposedBy + ":" + status;
    }

    public boolean isWriter(Long contributorId) {
        return starterId.equals(contributorId) || Objects.equals(partnerId, contributorId);
    }

    public boolean isFinished() {
        return status == NovelStatus.FINISHED;
    }

    public Passage last() {
        return passages.getLast();
    }

    /** 대목을 이어 붙인 본문. 대목 사이는 한 줄 띄운다. */
    public String text() {
        return String.join("\n\n", passages.stream().map(Passage::body).toList());
    }

    private void requireWriting(String message) {
        if (isFinished()) {
            throw DomainException.rule(message);
        }
    }

    private void requireWriter(Contributor writer) {
        if (!isWriter(writer.id())) {
            throw DomainException.forbidden("두 사람이 쓰는 소설이에요. 읽을 수만 있어요.");
        }
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 소설입니다.");
        }
        this.id = Objects.requireNonNull(id);
    }

    public Long id() {
        return id;
    }

    public Long anthologyId() {
        return anthologyId;
    }

    public String title() {
        return title;
    }

    public Long starterId() {
        return starterId;
    }

    public Long partnerId() {
        return partnerId;
    }

    public NovelStatus status() {
        return status;
    }

    public Long endProposedBy() {
        return endProposedBy;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime finishedAt() {
        return finishedAt;
    }

    public List<Passage> passages() {
        return List.copyOf(passages);
    }
}
