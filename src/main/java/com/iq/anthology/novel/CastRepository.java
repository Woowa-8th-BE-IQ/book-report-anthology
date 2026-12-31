package com.iq.anthology.novel;

public interface CastRepository {

    /** 소설의 인물과 관계. 인물은 만든 순서대로. */
    Cast find(Novel novel);

    Character saveCharacter(Long novelId, Character character);

    void updateCharacter(Character character);

    /** 인물과, 그 인물에 닿은 관계를 지운다. */
    void deleteCharacter(Long characterId);

    /** 새 관계는 넣고, 이미 저장된 관계는 고쳐 쓴다. */
    Relation saveRelation(Long novelId, Relation relation);

    void deleteRelation(Long relationId);
}
