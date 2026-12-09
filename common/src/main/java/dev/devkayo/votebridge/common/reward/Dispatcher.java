package dev.devkayo.votebridge.common.reward;

public interface Dispatcher {

    void dispatch(RewardAction action);
}
