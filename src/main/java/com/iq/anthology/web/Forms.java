package com.iq.anthology.web;

import com.iq.anthology.essay.Essay;

/** 화면 폼 바인딩용. 검증은 도메인이 한다. */
public final class Forms {

    private Forms() {
    }

    /** 짧은 칸(제목·이름 등)을 되돌려 줄 때의 상한. 도메인 상한(가장 긴 것이 책 제목 100자)보다 넉넉하다. */
    static final int SHORT_FIELD_KEEP = 300;

    /**
     * 오류와 함께 원래 화면으로 되돌려 보내는 폼. 되돌려 보내는 동안 세션에 잠깐 담기므로, 그 전에 칸마다 길이를 자른다.
     * 자르지 않으면 받은 입력이 통째로(요청당 최대 수 MB) 세션에 남아, 로그인 없는 요청만으로 서버 메모리가 찬다.
     * 상한은 도메인 상한보다 넉넉해서, 조금 넘겨 쓴 글은 그대로 돌아와 고쳐 쓸 수 있다.
     */
    public interface Returnable {
        void clip();
    }

    static String clip(String value, int keep) {
        return value == null || value.length() <= keep ? value : value.substring(0, keep);
    }

    public static class OpenAnthology implements Returnable {
        private String title;
        private String bookTitle;
        private String bookAuthor;
        /** "11.30"처럼 사람이 쓴 그대로. 읽는 건 DueDates가 한다. */
        private String dueDate;
        private String nickname;
        private String realName;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBookTitle() { return bookTitle; }
        public void setBookTitle(String bookTitle) { this.bookTitle = bookTitle; }
        public String getBookAuthor() { return bookAuthor; }
        public void setBookAuthor(String bookAuthor) { this.bookAuthor = bookAuthor; }
        public String getDueDate() { return dueDate; }
        public void setDueDate(String dueDate) { this.dueDate = dueDate; }
        public String getNickname() { return nickname; }
        public void setNickname(String nickname) { this.nickname = nickname; }
        public String getRealName() { return realName; }
        public void setRealName(String realName) { this.realName = realName; }

        @Override
        public void clip() {
            title = Forms.clip(title, SHORT_FIELD_KEEP);
            bookTitle = Forms.clip(bookTitle, SHORT_FIELD_KEEP);
            bookAuthor = Forms.clip(bookAuthor, SHORT_FIELD_KEEP);
            dueDate = Forms.clip(dueDate, SHORT_FIELD_KEEP);
            nickname = Forms.clip(nickname, SHORT_FIELD_KEEP);
            realName = Forms.clip(realName, SHORT_FIELD_KEEP);
        }
    }

    public static class Join implements Returnable {
        private String nickname;
        private String realName;

        public String getNickname() { return nickname; }
        public void setNickname(String nickname) { this.nickname = nickname; }
        public String getRealName() { return realName; }
        public void setRealName(String realName) { this.realName = realName; }

        @Override
        public void clip() {
            nickname = Forms.clip(nickname, SHORT_FIELD_KEEP);
            realName = Forms.clip(realName, SHORT_FIELD_KEEP);
        }
    }

    public static class WriteEssay implements Returnable {
        private String title;
        private String quote;
        private String body;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getQuote() { return quote; }
        public void setQuote(String quote) { this.quote = quote; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }

        /** 본문·밑줄은 줄바꿈이 두 글자(CRLF)로 올 수 있어 도메인 상한의 두 배까지 돌려준다. */
        @Override
        public void clip() {
            title = Forms.clip(title, SHORT_FIELD_KEEP);
            quote = Forms.clip(quote, Essay.QUOTE_MAX * 2);
            body = Forms.clip(body, Essay.BODY_MAX * 2);
        }
    }

    /** 소설 시작: 제목, 함께 쓸 사람(비우면 처음 이어 쓰는 사람), 첫 대목. */
    public static class StartNovel implements Returnable {
        private String title;
        private Long partner;
        private String body;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public Long getPartner() { return partner; }
        public void setPartner(Long partner) { this.partner = partner; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }

        @Override
        public void clip() {
            title = Forms.clip(title, SHORT_FIELD_KEEP);
            body = Forms.clip(body, com.iq.anthology.novel.Passage.BODY_MAX * 2);
        }
    }

    /** 이어 쓰다 되돌아온 대목. 조금 넘겨 쓴 글은 그대로 돌아와 줄일 수 있다. */
    public static class Draft implements Returnable {
        private String body;

        public Draft(String body) { this.body = body; }
        public String getBody() { return body; }

        @Override
        public void clip() {
            body = Forms.clip(body, com.iq.anthology.novel.Passage.BODY_MAX * 2);
        }
    }

    /** 등장인물 한 사람: 이름, 한 줄 소개, 성격 키워드(쉼표로 나눔), 원하는 것, 두려워하는 것. */
    public static class Person implements Returnable {
        private String name;
        private String summary;
        private String traits;
        private String want;
        private String fear;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getSummary() { return summary; }
        public void setSummary(String summary) { this.summary = summary; }
        public String getTraits() { return traits; }
        public void setTraits(String traits) { this.traits = traits; }
        public String getWant() { return want; }
        public void setWant(String want) { this.want = want; }
        public String getFear() { return fear; }
        public void setFear(String fear) { this.fear = fear; }

        @Override
        public void clip() {
            name = Forms.clip(name, SHORT_FIELD_KEEP);
            summary = Forms.clip(summary, SHORT_FIELD_KEEP);
            traits = Forms.clip(traits, SHORT_FIELD_KEEP);
            want = Forms.clip(want, SHORT_FIELD_KEEP);
            fear = Forms.clip(fear, SHORT_FIELD_KEEP);
        }
    }
}
