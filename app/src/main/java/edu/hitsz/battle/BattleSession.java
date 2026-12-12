package edu.hitsz.battle;

/**
 * @brief 一局联机对战的本地状态。
 * <p>
 * 只存「界面需要知道的东西」：我是哪个阵营、对手叫什么、双方分数、是否已开局、
 * 是否已阵亡。胜负判定不在这里——那是服务端的事，客户端只接受 {@link BattleResult}。
 * <p>
 * 刻意做成纯 Java、无锁可变对象：所有写入都发生在主线程（回调已经 post 过来），
 * 读也只在主线程，因此不需要同步。
 */
public final class BattleSession {

    /** @brief 本方阵营，未开局时为空串。 */
    private String mySide = "";
    /** @brief 对手名字。 */
    private String rivalName = "";
    /** @brief 本局难度。 */
    private String difficulty = "normal";
    /** @brief 最近一次房间快照，可能在开局前被多次覆盖。 */
    private RoomInfo room;
    /** @brief 本方当前分数。 */
    private int myScore;
    /** @brief 对手当前分数。 */
    private int rivalScore;
    /** @brief 本方是否已阵亡（用于避免重复上报）。 */
    private boolean myDead;
    /** @brief 是否已收到开局报文。 */
    private boolean started;

    /**
     * @brief 把状态清回初始值，准备下一局。
     * <p>
     * 重开一局必须清干净：残留的分数会让第二局一开始就显示上一局的对手分。
     */
    public void reset() {
        mySide = "";
        rivalName = "";
        difficulty = "normal";
        room = null;
        myScore = 0;
        rivalScore = 0;
        myDead = false;
        started = false;
    }

    /**
     * @brief 吸收一条房间快照。
     *
     * @param info 房间快照
     */
    public void applyRoom(RoomInfo info) {
        room = info;
        if (info != null && !info.mySide().isEmpty()) {
            mySide = info.mySide();
        }
    }

    /**
     * @brief 记录开局信息。
     *
     * @param side       本方阵营
     * @param rival      对手名字
     * @param difficulty 难度
     */
    public void markStarted(String side, String rival, String difficulty) {
        mySide = side == null ? "" : side;
        rivalName = rival == null ? "" : rival;
        this.difficulty = difficulty == null || difficulty.isEmpty() ? "normal" : difficulty;
        started = true;
    }

    /**
     * @brief 记录本方分数。
     *
     * @param value 当前分数
     */
    public void noteMyScore(int value) {
        myScore = value;
    }

    /**
     * @brief 记录对手分数。
     *
     * @param value 对手当前分数
     */
    public void noteRivalScore(int value) {
        rivalScore = value;
    }

    /**
     * @brief 标记本方已阵亡，返回是否是第一次标记。
     * <p>
     * 用「第一次」作返回值，是为了让调用方能安全地重复调用而不会重复发报文。
     *
     * @return {@code true} 表示这是第一次标记
     */
    public boolean markDeadOnce() {
        if (myDead) {
            return false;
        }
        myDead = true;
        return true;
    }

    /**
     * @brief 本方阵营。
     *
     * @return {@code "A"} / {@code "B"}，未开局时为空串
     */
    public String mySide() {
        return mySide;
    }

    /**
     * @brief 对手名字。
     *
     * @return 对手名字，未开局时为空串
     */
    public String rivalName() {
        return rivalName;
    }

    /**
     * @brief 本局难度。
     *
     * @return 难度字符串
     */
    public String difficulty() {
        return difficulty;
    }

    /**
     * @brief 最近一次房间快照。
     *
     * @return 房间快照，可能为 {@code null}
     */
    public RoomInfo room() {
        return room;
    }

    /**
     * @brief 本方分数。
     *
     * @return 分数
     */
    public int myScore() {
        return myScore;
    }

    /**
     * @brief 对手分数。
     *
     * @return 分数
     */
    public int rivalScore() {
        return rivalScore;
    }

    /**
     * @brief 本方是否已阵亡。
     *
     * @return 是否已阵亡
     */
    public boolean myDead() {
        return myDead;
    }

    /**
     * @brief 是否已开局。
     *
     * @return 是否收到过 START
     */
    public boolean started() {
        return started;
    }
}
