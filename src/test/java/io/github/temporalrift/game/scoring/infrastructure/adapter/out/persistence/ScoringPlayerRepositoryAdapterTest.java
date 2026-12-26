package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScoringPlayerRepositoryAdapterTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();

    @Mock
    ScoringPlayerJpaRepository jpaRepository;

    @Mock
    ScoringContextPlayerJpaRepository factions;

    @InjectMocks
    ScoringPlayerRepositoryAdapter adapter;

    @Test
    void upsertPlayer_nullGameId_throws() {
        assertThatNullPointerException().isThrownBy(() -> adapter.upsertPlayer(null, PLAYER_ID, "Ada", 1));

        then(jpaRepository).should(never()).upsert(any(), any(), any(), any(), anyInt());
    }

    @Test
    void upsertPlayer_nullPlayerId_throws() {
        assertThatNullPointerException().isThrownBy(() -> adapter.upsertPlayer(GAME_ID, null, "Ada", 1));

        then(jpaRepository).should(never()).upsert(any(), any(), any(), any(), anyInt());
    }

    @Test
    void upsertPlayer_nullPlayerName_throws() {
        assertThatNullPointerException().isThrownBy(() -> adapter.upsertPlayer(GAME_ID, PLAYER_ID, null, 1));

        then(jpaRepository).should(never()).upsert(any(), any(), any(), any(), anyInt());
    }

    @Test
    void upsertPlayer_upsertsWithGeneratedIdAndGivenFields() {
        adapter.upsertPlayer(GAME_ID, PLAYER_ID, "Ada", 2);

        var idCaptor = ArgumentCaptor.forClass(UUID.class);
        then(jpaRepository).should().upsert(idCaptor.capture(), eq(GAME_ID), eq(PLAYER_ID), eq("Ada"), eq(2));
        assertThat(idCaptor.getValue()).isNotNull();
    }

    @Test
    void isParticipant_delegatesToJpaRepository() {
        given(jpaRepository.existsByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(true);

        assertThat(adapter.isParticipant(GAME_ID, PLAYER_ID)).isTrue();

        then(jpaRepository).should().existsByGameIdAndPlayerId(GAME_ID, PLAYER_ID);
    }
}
