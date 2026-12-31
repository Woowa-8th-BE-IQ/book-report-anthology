package com.iq.anthology.novel;

import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.Texts;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 소설의 등장인물. 둘이 같은 인물을 보고 쓰게 하는 공유 수첩의 한 장이다.
 *
 * <p>입체감은 칸의 수가 아니라 어긋남에서 나온다고 보고, 원하는 것과 두려워하는 것을 가운데 둔다.
 * 이름 말고는 모두 비워 둘 수 있다. x·y는 관계도 판 위의 자리(0~1 비율)다.
 */
public class Character {

    public static final int NAME_MAX = 20;
    public static final int SUMMARY_MAX = 60;
    public static final int TRAITS_MAX = 5;
    public static final int TRAIT_LENGTH_MAX = 12;
    public static final int MOTIVE_MAX = 100;

    private Long id;
    private String name;
    private String summary;
    private List<String> traits;
    private String want;
    private String fear;
    private double x;
    private double y;

    public Character(Long id, String name, String summary, List<String> traits, String want, String fear, double x,
                     double y) {
        this.id = id;
        this.name = Objects.requireNonNull(name);
        this.summary = summary;
        this.traits = List.copyOf(traits);
        this.want = want;
        this.fear = fear;
        this.x = x;
        this.y = y;
    }

    static Character create(String name, String summary, String traits, String want, String fear, double x,
                            double y) {
        Character character = new Character(null, "?", null, List.of(), null, null, clamp(x), clamp(y));
        character.describe(name, summary, traits, want, fear);
        return character;
    }

    /** traits는 쉼표나 줄바꿈으로 나눠 적은 성격 키워드. */
    void describe(String name, String summary, String traits, String want, String fear) {
        this.name = Texts.required(name, "이름", 1, NAME_MAX);
        this.summary = Texts.optional(summary, "한 줄 소개", SUMMARY_MAX);
        this.traits = keywords(traits);
        this.want = Texts.optional(want, "원하는 것", MOTIVE_MAX);
        this.fear = Texts.optional(fear, "두려워하는 것", MOTIVE_MAX);
    }

    void moveTo(double x, double y) {
        this.x = clamp(x);
        this.y = clamp(y);
    }

    private static List<String> keywords(String text) {
        if (text == null) {
            return List.of();
        }
        List<String> words = Arrays.stream(text.split("[,，、\\n]")).map(String::strip)
                .filter(word -> !word.isEmpty()).distinct().toList();
        if (words.size() > TRAITS_MAX) {
            throw DomainException.rule("성격 키워드는 " + TRAITS_MAX + "개까지 적을 수 있어요. (지금 " + words.size() + "개)");
        }
        for (String word : words) {
            if (word.codePointCount(0, word.length()) > TRAIT_LENGTH_MAX) {
                throw DomainException.rule("성격 키워드는 하나에 " + TRAIT_LENGTH_MAX + "자까지예요: " + word);
            }
        }
        return words;
    }

    /** 판 밖으로 나가지 않게, 숫자가 아니면 가운데로. */
    private static double clamp(double value) {
        return Double.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0.5;
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 인물입니다.");
        }
        this.id = Objects.requireNonNull(id);
    }

    public Long id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String summary() {
        return summary;
    }

    public List<String> traits() {
        return traits;
    }

    /** 고치는 칸에 다시 넣을 때: 쉼표로 이은 키워드. */
    public String traitsText() {
        return String.join(", ", traits);
    }

    public String want() {
        return want;
    }

    public String fear() {
        return fear;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }
}
