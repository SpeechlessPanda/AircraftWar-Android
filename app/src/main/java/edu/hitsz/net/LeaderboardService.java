package edu.hitsz.net;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * @brief 榜单与挑战的网络门面：拉取、合并、上传、冲突重试全在这里。
 * <p>
 * 只依赖 {@link HttpTransport}，不 import 任何 Android 类型，因此可以在 JVM
 * 单测里用内存假网络跑完整流程；界面层（{@code ui} 包）只拿它返回的
 * {@link GlobalLeaderboard} / {@link Challenge} 渲染。
 * <p>
 * 三条约定：
 * <ul>
 *   <li><b>写入带冲突重试</b>：先读远端分片拿 sha，合并自己的成绩，再写回。
 *       期间别人也写了就会冲突，重读重试最多 {@link #WRITE_RETRIES} 次。</li>
 *   <li><b>读取失败不抛</b>：没网、4xx、坏 JSON 都换算成 {@link NetStatus}，
 *       由界面决定提示。一个分片坏掉时用其余分片照常展示。</li>
 *   <li><b>次数只增不减</b>：挑战次数在本机与远端各存一份，合并取较大值，
 *       防止「重装应用刷次数」或「断网重挑战」。</li>
 * </ul>
 * <p>
 * 令牌用于写入，由外部传入（见 {@code BuildConfig}）。为空时读操作照常，
 * 写操作返回 {@link NetStatus#NO_TOKEN}。
 */
public final class LeaderboardService {

    /** @brief 写入冲突时的最大重试次数。 */
    private static final int WRITE_RETRIES = 3;

    /** @brief 传输实现。 */
    private final HttpTransport transport;
    /** @brief 写入令牌，可为空。 */
    private final String token;
    /** @brief 只读地址前缀，测试时可替换成假地址。 */
    private final String rawBase;
    /** @brief API 地址前缀，测试时可替换。 */
    private final String apiBase;

    /**
     * @brief 用默认地址创建服务。
     *
     * @param transport 传输实现
     * @param token     写入令牌，可为 {@code null}
     */
    public LeaderboardService(HttpTransport transport, String token) {
        this(transport, token, NetConfig.rawBase(), "https://gitee.com/api/v5/repos/"
                + NetConfig.OWNER + "/" + NetConfig.REPO + "/contents/");
    }

    /**
     * @brief 完整构造，测试用。
     *
     * @param transport 传输实现
     * @param token     写入令牌
     * @param rawBase   只读前缀，必须以斜杠结尾
     * @param apiBase   API 前缀，必须以斜杠结尾
     */
    public LeaderboardService(HttpTransport transport, String token, String rawBase, String apiBase) {
        this.transport = transport;
        this.token = token == null ? "" : token.trim();
        this.rawBase = rawBase;
        this.apiBase = apiBase;
    }

    /**
     * @brief 是否配置了写入令牌。
     * @return 令牌非空时返回 {@code true}
     */
    public boolean canUpload() {
        return !token.isEmpty();
    }

    // ------------------------------------------------------------------ //
    // 读取
    // ------------------------------------------------------------------ //

    /**
     * @brief 拉取全服总榜。
     * <p>
     * 逐个读取 4 个分片：某个分片失败（404、坏 JSON）只是少了那部分数据，
     * 其余照常合并。全部失败才返回失败状态。
     *
     * @param selfName 当前玩家名，用于标记自己，可以为 {@code null}
     * @return 合并后的榜单
     */
    public NetResult<GlobalLeaderboard> loadGlobal(String selfName) {
        List<Shard> shards = new ArrayList<>(NetConfig.SHARD_COUNT);
        int failures = 0;
        NetStatus worst = NetStatus.OK;
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            String path = NetConfig.leaderboardShardPath(i);
            try {
                HttpResult response = get(path);
                if (response.code == 404) {
                    shards.add(new Shard(NetConfig.MODES));
                    continue;
                }
                if (!response.isSuccess()) {
                    failures++;
                    worst = statusFor(response.code);
                    shards.add(new Shard(NetConfig.MODES));
                    continue;
                }
                Shard parsed = Shard.parse(response.body, NetConfig.MODES);
                if (parsed.malformed()) {
                    // 分片正文坏掉只损失这一片，不影响整页展示，但要提示不完整。
                    failures++;
                    worst = NetStatus.UNSUPPORTED;
                }
                shards.add(parsed);
            } catch (IOException e) {
                failures++;
                worst = NetStatus.OFFLINE;
                shards.add(new Shard(NetConfig.MODES));
            }
        }
        if (failures == NetConfig.SHARD_COUNT) {
            return NetResult.fail(worst, failureMessage(worst));
        }
        GlobalLeaderboard merged = GlobalLeaderboard.merge(shards, NetConfig.MODES, selfName);
        if (failures > 0) {
            return NetResult.ok(merged, "部分数据拉取失败，榜单可能不完整");
        }
        return NetResult.ok(merged, "");
    }

    /**
     * @brief 拉取挑战索引。
     *
     * @return 索引
     */
    public NetResult<ChallengeIndex> loadIndex() {
        try {
            HttpResult response = get("challenges/index.json");
            if (response.code == 404) {
                return NetResult.ok(new ChallengeIndex("", new ArrayList<String>()), "远端还没有挑战");
            }
            if (!response.isSuccess()) {
                NetStatus status = statusFor(response.code);
                return NetResult.fail(status, failureMessage(status));
            }
            return NetResult.ok(ChallengeIndex.parse(response.body), "");
        } catch (IOException e) {
            return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
        }
    }

    /**
     * @brief 拉取一个挑战的定义。
     *
     * @param id 挑战标识
     * @return 挑战
     */
    public NetResult<Challenge> loadChallenge(String id) {
        if (id == null || id.trim().isEmpty()) {
            return NetResult.fail(NetStatus.UNSUPPORTED, "挑战标识为空");
        }
        try {
            HttpResult response = get(Challenge.challengePath(id.trim()));
            if (response.code == 404) {
                return NetResult.fail(NetStatus.SERVER_ERROR, "挑战文件不存在");
            }
            if (!response.isSuccess()) {
                NetStatus status = statusFor(response.code);
                return NetResult.fail(status, failureMessage(status));
            }
            Challenge challenge = Challenge.parse(response.body);
            if (challenge == null) {
                return NetResult.fail(NetStatus.UNSUPPORTED, "挑战数据格式无法识别");
            }
            return NetResult.ok(challenge, "");
        } catch (IOException e) {
            return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
        }
    }

    /**
     * @brief 拉取某个挑战的全服榜单。
     *
     * @param challenge 挑战
     * @param selfName  当前玩家名
     * @return 榜单
     */
    public NetResult<GlobalLeaderboard> loadChallengeBoard(Challenge challenge, String selfName) {
        if (challenge == null) {
            return NetResult.fail(NetStatus.UNSUPPORTED, "挑战为空");
        }
        List<String> modes = Arrays.asList(NetConfig.CHALLENGE_MODE);
        List<Shard> shards = new ArrayList<>(NetConfig.SHARD_COUNT);
        int failures = 0;
        NetStatus worst = NetStatus.OK;
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            try {
                HttpResult response = get(challenge.shardPath(i));
                if (response.code == 404) {
                    shards.add(new Shard(modes));
                    continue;
                }
                if (!response.isSuccess()) {
                    failures++;
                    worst = statusFor(response.code);
                    shards.add(new Shard(modes));
                    continue;
                }
                Shard parsed = Shard.parse(response.body, modes);
                if (parsed.malformed()) {
                    failures++;
                    worst = NetStatus.UNSUPPORTED;
                }
                shards.add(parsed);
            } catch (IOException e) {
                failures++;
                worst = NetStatus.OFFLINE;
                shards.add(new Shard(modes));
            }
        }
        if (failures == NetConfig.SHARD_COUNT) {
            return NetResult.fail(worst, failureMessage(worst));
        }
        GlobalLeaderboard merged = GlobalLeaderboard.merge(shards, modes, selfName);
        if (failures > 0) {
            return NetResult.ok(merged, "部分数据拉取失败，榜单可能不完整");
        }
        return NetResult.ok(merged, "");
    }

    // ------------------------------------------------------------------ //
    // 写入：全服总榜
    // ------------------------------------------------------------------ //

    /**
     * @brief 把玩家三模式最好成绩上传到总榜分片。
     * <p>
     * 只上传「本次确实更高」的成绩由服务端合并逻辑保证：先读到自己分片的
     * 现有记录，逐模式比较，只有更高时才替换。重复上传同样的分数是幂等的。
     *
     * @param playerName 玩家名
     * @param best       模式 → 本地最好成绩，允许只含部分模式
     * @return 上传结果，成功时附带是否刷新了个人纪录
     */
    public NetResult<Boolean> uploadGlobal(String playerName, Map<String, BestScore> best) {
        if (!canUpload()) {
            return NetResult.fail(NetStatus.NO_TOKEN, "未配置上传凭据，只能查看榜单");
        }
        if (playerName == null || playerName.trim().isEmpty()) {
            return NetResult.fail(NetStatus.UNSUPPORTED, "玩家名为空");
        }
        int shardIndex = PlayerKey.shardOf(playerName, NetConfig.SHARD_COUNT);
        String key = PlayerKey.of(playerName);
        String path = NetConfig.leaderboardShardPath(shardIndex);
        Exception lastError = null;
        for (int attempt = 0; attempt < WRITE_RETRIES; attempt++) {
            try {
                RemoteFile remote = readForWrite(path);
                Shard shard = Shard.parse(remote.text, NetConfig.MODES);
                PlayerRecord record = shard.players().get(key);
                if (record == null) {
                    record = new PlayerRecord(key, playerName.trim());
                    shard.players().put(key, record);
                }
                boolean improved = false;
                for (String mode : NetConfig.MODES) {
                    BestScore incoming = best.get(mode);
                    if (incoming != null && record.submit(mode, incoming.score(), incoming.time())) {
                        improved = true;
                    }
                }
                shard.recomputeTop();
                if (!improved && remote.exists) {
                    // 本地没有更高的分数，远端已经是最终状态，省掉一次写入。
                    return NetResult.ok(false, "榜上已有更高分，本次未覆盖");
                }
                NetResult<Boolean> written = write(path, shard.toJson(), remote.sha,
                        "score: " + playerName.trim());
                if (written != null) {
                    if (written.isOk()) {
                        return NetResult.ok(improved, improved ? "成绩已上传" : "成绩已同步");
                    }
                    if (written.status != NetStatus.CONFLICT) {
                        return written;
                    }
                }
            } catch (ServerException e) {
                lastError = e;
            } catch (Json.JsonException e) {
                lastError = e;
            }
        }
        if (lastError instanceof ServerException) {
            int code = ((ServerException) lastError).code;
            if (code == 0) {
                // 传输层连接失败被包成 ServerException(0)，语义上就是断网。
                return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
            }
            NetStatus status = statusFor(code);
            return NetResult.fail(status, failureMessage(status));
        }
        if (lastError instanceof IOException) {
            return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
        }
        return NetResult.fail(NetStatus.CONFLICT, "有别人同时在上传，稍后再试");
    }

    /**
     * @brief 把远端所有榜单里属于某玩家的记录改名为新用户名。
     * <p>
     * 为什么必须遍历全部分片：分片下标由 {@code sha256(名字)} 决定，改名后
     * 该玩家落到另一个分片，旧分片里的记录不会自动跟着走。所以两个位置都要处理：
     * 旧分片删掉旧键，新分片写入新键（若该玩家本来就在新分片有记录，按分数取高
     * 合并，避免丢掉历史最好成绩）。
     * <p>
     * 同时覆盖三模式总榜与所有挑战分片。挑战分片要读索引才能知道有哪些；索引读不到
     * 只影响挑战部分，总榜改名照常进行，返回的说明里会带上这一点。
     *
     * @param fromName 旧用户名（已清洗）
     * @param toName   新用户名（已清洗）
     * @return 成功时附带的说明；失败返回错误状态
     */
    public NetResult<Integer> renamePlayer(String fromName, String toName) {
        if (!canUpload()) {
            return NetResult.fail(NetStatus.NO_TOKEN, "未配置上传凭据，改名只在本机生效");
        }
        String from = fromName == null ? "" : fromName.trim();
        String to = toName == null ? "" : toName.trim();
        if (from.isEmpty() || to.isEmpty()) {
            return NetResult.fail(NetStatus.UNSUPPORTED, "用户名不能为空");
        }
        if (from.equals(to)) {
            return NetResult.ok(0, "用户名未改变");
        }
        int shards = NetConfig.SHARD_COUNT;
        int fromIndex = PlayerKey.shardOf(from, shards);
        int toIndex = PlayerKey.shardOf(to, shards);
        String fromKey = PlayerKey.of(from);
        String toKey = PlayerKey.of(to);

        int moved = 0;
        try {
            // 1) 三模式总榜。
            // 同分片：就地改写键与名字。
            // 不同分片：从旧分片读出成绩 → 写进新分片 → 再删旧分片。
            // 顺序不能反：先删旧分片再写新分片，一旦写失败成绩就没了。
            if (fromIndex == toIndex) {
                moved += moveInShard(NetConfig.leaderboardShardPath(fromIndex), NetConfig.MODES,
                        from, to, fromKey, toKey);
            } else {
                PlayerRecord source = readRecord(NetConfig.leaderboardShardPath(fromIndex),
                        NetConfig.MODES, fromKey);
                if (source != null) {
                    moved += writeIntoShard(NetConfig.leaderboardShardPath(toIndex), NetConfig.MODES,
                            from, to, source, toKey);
                    removeFromShard(NetConfig.leaderboardShardPath(fromIndex), NetConfig.MODES, fromKey);
                }
            }
            // 2) 挑战分片：逐个已发布挑战处理。挑战失败不应让总榜改名整体失败，
            //    因此单个挑战的异常只记下来，最后一起报告。
            List<String> failed = new ArrayList<>();
            List<String> challengeIds = loadAllChallengeIds();
            List<String> modes = Arrays.asList(NetConfig.CHALLENGE_MODE);
            for (String id : challengeIds) {
                try {
                    Challenge challenge = new Challenge(id, id, NetConfig.MODES.get(0), 0L, 1.0, 3, "",
                            new ArrayList<String>());
                    if (fromIndex == toIndex) {
                        moveInShard(challenge.shardPath(fromIndex), modes, from, to, fromKey, toKey);
                    } else {
                        PlayerRecord source = readRecord(challenge.shardPath(fromIndex), modes, fromKey);
                        if (source != null) {
                            writeIntoShard(challenge.shardPath(toIndex), modes, from, to, source, toKey);
                            removeFromShard(challenge.shardPath(fromIndex), modes, fromKey);
                        }
                    }
                } catch (ServerException e) {
                    failed.add(id);
                }
            }
            if (!failed.isEmpty()) {
                return NetResult.ok(moved, "总榜已改名；" + failed.size() + " 个挑战同步失败，稍后重试");
            }
        } catch (ServerException e) {
            NetStatus status = e.code == 0 ? NetStatus.OFFLINE : statusFor(e.code);
            return NetResult.fail(status, failureMessage(status));
        }
        return NetResult.ok(moved, "云端已同步改名");
    }

    /**
     * @brief 读取全部已发布挑战的标识。
     *
     * @return 标识列表；索引读不到时返回空列表
     */
    private List<String> loadAllChallengeIds() {
        List<String> ids = new ArrayList<>();
        NetResult<ChallengeIndex> index = loadIndex();
        if (!index.isOk() || index.value == null) {
            return ids;
        }
        // 索引里保存了最近若干个挑战；逐个改名，历史挑战的成绩也要跟着换名字。
        for (String id : index.value.ids()) {
            if (id != null && !id.trim().isEmpty() && !ids.contains(id.trim())) {
                ids.add(id.trim());
            }
        }
        return ids;
    }

    /**
     * @brief 在一个分片里把旧键搬到新键，并按分数取高合并。
     *
     * @param path      分片路径
     * @param modes     模式集合
     * @param fromName  旧名字
     * @param toName    新名字
     * @param fromKey   旧键
     * @param toKey     新键
     * @param sameShard 新旧键是否在同一分片
     * @return 搬运的记录条数
     */
    private int moveInShard(String path, List<String> modes, String fromName, String toName,
            String fromKey, String toKey) throws ServerException {
        for (int attempt = 0; attempt < WRITE_RETRIES; attempt++) {
            try {
                RemoteFile remote = readForWrite(path);
                Shard shard = Shard.parse(remote.text, modes);
                PlayerRecord source = shard.players().get(fromKey);
                if (source == null) {
                    return 0;
                }
                PlayerRecord target = shard.players().get(toKey);
                if (target == null) {
                    target = new PlayerRecord(toKey, toName);
                    shard.players().put(toKey, target);
                }
                mergeBest(source, target, modes);
                target.rename(toName);
                // 旧键一律删掉：同一分片里新旧键并存会被当成两个人。
                shard.players().remove(fromKey);
                shard.recomputeTop();
                NetResult<Boolean> written = write(path, shard.toJson(), remote.sha,
                        "rename: " + fromName + " -> " + toName);
                if (written != null) {
                    if (written.isOk()) {
                        return 1;
                    }
                    if (written.status != NetStatus.CONFLICT) {
                        throw new ServerException(0, written.message);
                    }
                }
            } catch (ServerException e) {
                if (attempt + 1 >= WRITE_RETRIES) {
                    throw e;
                }
            } catch (Json.JsonException e) {
                if (attempt + 1 >= WRITE_RETRIES) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /**
     * @brief 读出某分片里指定键的记录。
     *
     * @param path   分片路径
     * @param modes  模式集合
     * @param key    玩家键
     * @return 记录；不存在时返回 {@code null}
     */
    private PlayerRecord readRecord(String path, List<String> modes, String key)
            throws ServerException {
        RemoteFile remote = readForWrite(path);
        Shard shard = Shard.parse(remote.text, modes);
        return shard.players().get(key);
    }

    /**
     * @brief 把一条记录并入目标分片（键换成新键，分数取高）。
     *
     * @param path     目标分片
     * @param modes    模式集合
     * @param fromName 旧名字，用于提交说明
     * @param toName   新名字
     * @param source   源记录
     * @param toKey    新键
     * @return 写入成功返回 1，否则 0
     */
    private int writeIntoShard(String path, List<String> modes, String fromName, String toName,
            PlayerRecord source, String toKey) throws ServerException {
        for (int attempt = 0; attempt < WRITE_RETRIES; attempt++) {
            try {
                RemoteFile remote = readForWrite(path);
                Shard shard = Shard.parse(remote.text, modes);
                PlayerRecord target = shard.players().get(toKey);
                if (target == null) {
                    target = new PlayerRecord(toKey, toName);
                    shard.players().put(toKey, target);
                }
                mergeBest(source, target, modes);
                Integer attempts = source.attempts();
                if (attempts != null) {
                    Integer existing = target.attempts();
                    target.setAttempts(existing == null ? attempts : Math.max(existing, attempts));
                }
                target.rename(toName);
                shard.recomputeTop();
                NetResult<Boolean> written = write(path, shard.toJson(), remote.sha,
                        "rename: " + fromName + " -> " + toName);
                if (written != null) {
                    if (written.isOk()) {
                        return 1;
                    }
                    if (written.status != NetStatus.CONFLICT) {
                        throw new ServerException(0, written.message);
                    }
                }
            } catch (ServerException e) {
                if (attempt + 1 >= WRITE_RETRIES) {
                    throw e;
                }
            } catch (Json.JsonException e) {
                if (attempt + 1 >= WRITE_RETRIES) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /**
     * @brief 把 source 里每个模式的更好成绩并入 target。
     *
     * @param source 源记录
     * @param target 目标记录
     * @param modes  模式集合
     */
    private static void mergeBest(PlayerRecord source, PlayerRecord target, List<String> modes) {
        for (String mode : modes) {
            BestScore best = source.best(mode);
            if (best == null) {
                continue;
            }
            BestScore existing = target.best(mode);
            if (existing == null || Shard.compare(best, existing) < 0) {
                target.put(mode, best.score(), best.time());
            }
        }
    }

    /**
     * @brief 从分片里彻底移除某个键。
     *
     * @param path    分片路径
     * @param modes   模式集合
     * @param fromKey 要移除的键
     */
    private void removeFromShard(String path, List<String> modes, String fromKey)
            throws ServerException {
        for (int attempt = 0; attempt < WRITE_RETRIES; attempt++) {
            try {
                RemoteFile remote = readForWrite(path);
                Shard shard = Shard.parse(remote.text, modes);
                if (!shard.players().containsKey(fromKey)) {
                    return;
                }
                shard.players().remove(fromKey);
                shard.recomputeTop();
                NetResult<Boolean> written = write(path, shard.toJson(), remote.sha,
                        "rename: drop old key");
                if (written != null && written.isOk()) {
                    return;
                }
            } catch (Json.JsonException e) {
                return;
            }
        }
    }

    // ------------------------------------------------------------------ //
    // 写入：特殊挑战
    // ------------------------------------------------------------------ //

    /**
     * @brief 读取自己在某个挑战分片里的已用次数。
     * <p>
     * 用于跨设备同步：本机记 1 次、远端记 2 次时以 2 为准。
     *
     * @param challenge 挑战
     * @param playerName 玩家名
     * @return 次数；读不到时返回 {@code null}
     */
    public Integer loadAttempts(Challenge challenge, String playerName) {
        if (challenge == null || playerName == null || playerName.trim().isEmpty()) {
            return null;
        }
        int shardIndex = PlayerKey.shardOf(playerName, NetConfig.SHARD_COUNT);
        try {
            HttpResult response = get(challenge.shardPath(shardIndex));
            if (!response.isSuccess()) {
                return null;
            }
            Shard shard = Shard.parse(response.body, Arrays.asList(NetConfig.CHALLENGE_MODE));
            PlayerRecord record = shard.players().get(PlayerKey.of(playerName));
            return record == null ? null : record.attempts();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @brief 上传挑战成绩与已用次数。
     * <p>
     * 次数取「远端已有值」和「本地值」的较大者，再夹到上限：这样无论哪边
     * 记漏都不会让玩家多挑战，也不会因为断网少记一次就凭空恢复次数。
     *
     * @param challenge  挑战
     * @param playerName 玩家名
     * @param score      本局得分
     * @param time       达成时间
     * @param usedLocal  本机记录的已用次数
     * @return 上传结果
     */
    public NetResult<Boolean> uploadChallenge(Challenge challenge, String playerName,
            int score, String time, int usedLocal) {
        if (!canUpload()) {
            return NetResult.fail(NetStatus.NO_TOKEN, "未配置上传凭据，成绩只保存在本机");
        }
        if (challenge == null || playerName == null || playerName.trim().isEmpty()) {
            return NetResult.fail(NetStatus.UNSUPPORTED, "挑战或玩家名为空");
        }
        int shardIndex = PlayerKey.shardOf(playerName, NetConfig.SHARD_COUNT);
        String key = PlayerKey.of(playerName);
        String path = challenge.shardPath(shardIndex);
        Exception lastError = null;
        for (int attempt = 0; attempt < WRITE_RETRIES; attempt++) {
            try {
                RemoteFile remote = readForWrite(path);
                Shard shard = Shard.parse(remote.text, Arrays.asList(NetConfig.CHALLENGE_MODE));
                PlayerRecord record = shard.players().get(key);
                if (record == null) {
                    record = new PlayerRecord(key, playerName.trim());
                    shard.players().put(key, record);
                }
                boolean improved = record.submit(NetConfig.CHALLENGE_MODE, score, time);
                int remoteUsed = record.attempts() == null ? 0 : record.attempts();
                record.setAttempts(Math.min(challenge.maxAttempts(),
                        Math.max(remoteUsed, Math.max(0, usedLocal))));
                shard.recomputeTop();
                NetResult<Boolean> written = write(path, shard.toJson(), remote.sha,
                        "challenge score: " + playerName.trim());
                if (written != null) {
                    if (written.isOk()) {
                        return NetResult.ok(improved, improved ? "成绩已上传" : "成绩已同步");
                    }
                    if (written.status != NetStatus.CONFLICT) {
                        return written;
                    }
                }
            } catch (ServerException e) {
                lastError = e;
            } catch (Json.JsonException e) {
                lastError = e;
            }
        }
        if (lastError instanceof ServerException) {
            int code = ((ServerException) lastError).code;
            if (code == 0) {
                // 传输层连接失败被包成 ServerException(0)，语义上就是断网。
                return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
            }
            NetStatus status = statusFor(code);
            return NetResult.fail(status, failureMessage(status));
        }
        if (lastError instanceof IOException) {
            return NetResult.fail(NetStatus.OFFLINE, failureMessage(NetStatus.OFFLINE));
        }
        return NetResult.fail(NetStatus.CONFLICT, "有别人同时在上传，稍后再试");
    }

    // ------------------------------------------------------------------ //
    // 底层
    // ------------------------------------------------------------------ //

    /**
     * @brief 一次只读 GET。
     *
     * @param path 仓库内路径
     * @return 响应
     * @throws IOException 连接失败
     */
    private HttpResult get(String path) throws IOException {
        // Gitee 的 raw 地址走 CDN，刚提交的文件会返回旧内容（约 1 分钟），
        // 加查询串也绕不开（不同参数仍可能命中不同副本）。
        // 因此优先走 OpenAPI 读文件内容：它直接读仓库，不经过 CDN。
        HttpResult api = transport.request("GET",
                apiBase + encodePath(path) + "?ref=" + NetConfig.BRANCH, null, token);
        if (api.isSuccess()) {
            String text = fileTextOf(api.body);
            if (text != null) {
                return new HttpResult(200, text);
            }
        }
        // 没有令牌、被限流或响应结构不认识时才回落 raw。
        // 注意：这一层不写日志——它被纯 JVM 单测直接调用，android.util.Log 在那里是桩。
        String cacheBuster = "?t=" + System.nanoTime();
        return transport.request("GET", rawBase + encodePath(path) + cacheBuster, null, null);
    }

    /**
     * @brief 从「读文件」接口的响应里取出正文。
     *
     * @param body 响应正文
     * @return 文件文本；结构不认识时返回 {@code null}
     */
    private static String fileTextOf(String body) {
        if (body == null) {
            return null;
        }
        try {
            Object parsed = Json.parse(body);
            if (!(parsed instanceof Map)) {
                return null;
            }
            Object content = ((Map<?, ?>) parsed).get("content");
            return content instanceof String ? decodeBase64((String) content) : null;
        } catch (Json.JsonException e) {
            return null;
        }
    }

    /**
     * @brief 读取用于写入的文件（带 sha）。文件不存在时 {@code exists=false}。
     *
     * @param path 仓库内路径
     * @return 正文与 sha
     * @throws IOException 连接失败
     */
    private RemoteFile readForWrite(String path) throws ServerException {
        HttpResult response;
        try {
            response = transport.request("GET",
                    apiBase + encodePath(path) + "?ref=" + NetConfig.BRANCH, null, token);
        } catch (IOException e) {
            throw new ServerException(0, e.toString());
        }
        if (response.code == 404) {
            return new RemoteFile(false, "", null);
        }
        if (!response.isSuccess()) {
            throw new ServerException(response.code, response.body);
        }
        Object parsed;
        try {
            parsed = Json.parse(response.body);
        } catch (Json.JsonException e) {
            throw e;
        }
        if (!(parsed instanceof Map)) {
            // Gitee 对不存在的路径返回空数组，按「不存在」处理。
            return new RemoteFile(false, "", null);
        }
        Map<?, ?> object = (Map<?, ?>) parsed;
        Object content = object.get("content");
        Object sha = object.get("sha");
        String text = "";
        if (content instanceof String) {
            text = decodeBase64((String) content);
        }
        return new RemoteFile(true, text, sha instanceof String ? (String) sha : null);
    }

    /**
     * @brief 写入文件；冲突时返回 {@link NetStatus#CONFLICT} 由上层重试。
     *
     * @param path 路径
     * @param text 正文
     * @param sha  远端当前版本的 sha，{@code null} 表示新建
     * @param message 提交说明
     * @return 结果；{@code null} 表示冲突，应重试
     * @throws IOException 连接失败
     */
    private NetResult<Boolean> write(String path, String text, String sha, String message)
            throws ServerException {
        StringBuilder body = new StringBuilder(text.length() + 256);
        body.append("{\"content\": ").append(Json.quote(encodeBase64(text)))
                .append(", \"message\": ").append(Json.quote(message))
                .append(", \"branch\": ").append(Json.quote(NetConfig.BRANCH));
        if (sha != null && !sha.isEmpty()) {
            body.append(", \"sha\": ").append(Json.quote(sha));
        }
        body.append("}");
        String method = sha != null && !sha.isEmpty() ? "PUT" : "POST";
        HttpResult response;
        try {
            response = transport.request(method, apiBase + encodePath(path), body.toString(), token);
        } catch (IOException e) {
            throw new ServerException(0, e.toString());
        }
        if (response.isSuccess()) {
            return NetResult.ok(Boolean.TRUE);
        }
        if (response.code == 409 || response.code == 422 || response.code == 400) {
            // Gitee 的「sha missing / sha mismatch」都用 400 表达，统一按冲突重试。
            String detail = response.body == null ? "" : response.body;
            if (detail.contains("sha") || response.code == 409) {
                return null;
            }
        }
        NetStatus status = statusFor(response.code);
        return NetResult.fail(status, failureMessage(status));
    }

    /**
     * @brief 把路径按段编码，保留斜杠。
     *
     * @param path 相对路径
     * @return 编码后的路径
     */
    static String encodePath(String path) {
        String[] segments = path.split("/");
        StringBuilder out = new StringBuilder(path.length() + 16);
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                out.append('/');
            }
            out.append(urlEncode(segments[i]));
        }
        return out.toString();
    }

    /**
     * @brief 单段 URL 编码，空格转 {@code %20} 而不是 {@code +}。
     *
     * @param segment 原文
     * @return 编码结果
     */
    private static String urlEncode(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }

    /**
     * @brief Base64 编码。
     *
     * @param text 原文
     * @return 编码结果
     */
    private static String encodeBase64(String text) {
        try {
            return java.util.Base64.getEncoder()
                    .encodeToString(text.getBytes("UTF-8"));
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }

    /**
     * @brief Base64 解码，忽略换行。
     *
     * @param text 编码文本
     * @return 解码结果
     */
    private static String decodeBase64(String text) {
        String compact = text.replace("\n", "").replace("\r", "").replace(" ", "");
        try {
            return new String(java.util.Base64.getDecoder().decode(compact), "UTF-8");
        } catch (IllegalArgumentException e) {
            return "";
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }

    /**
     * @brief HTTP 状态码到业务状态的映射。
     *
     * @param code 状态码
     * @return 业务状态
     */
    private static NetStatus statusFor(int code) {
        if (code == 401 || code == 403) {
            return NetStatus.NO_TOKEN;
        }
        if (code == 404) {
            return NetStatus.SERVER_ERROR;
        }
        return NetStatus.SERVER_ERROR;
    }

    /**
     * @brief 状态对应的用户提示。
     *
     * @param status 状态
     * @return 中文说明
     */
    static String failureMessage(NetStatus status) {
        switch (status) {
            case OFFLINE:
                return "网络不可用，请检查连接";
            case NO_TOKEN:
                return "上传凭据无效，只能查看榜单";
            case UNSUPPORTED:
                return "数据格式无法识别，请更新客户端";
            case CONFLICT:
                return "有别人同时在上传，稍后再试";
            case SERVER_ERROR:
            default:
                return "服务器暂时不可用，稍后再试";
        }
    }

    /** @brief 远端文件的内容与版本。 */
    private static final class RemoteFile {
        /** @brief 是否存在。 */
        final boolean exists;
        /** @brief 正文。 */
        final String text;
        /** @brief 版本 sha。 */
        final String sha;

        /**
         * @brief 创建。
         *
         * @param exists 是否存在
         * @param text   正文
         * @param sha    版本
         */
        RemoteFile(boolean exists, String text, String sha) {
            this.exists = exists;
            this.text = text;
            this.sha = sha;
        }
    }

    /** @brief 服务端返回了非预期状态。 */
    static final class ServerException extends IOException {
        /** @brief 状态码。 */
        final int code;

        /**
         * @brief 创建。
         *
         * @param code   状态码
         * @param detail 正文
         */
        ServerException(int code, String detail) {
            super("HTTP " + code + ": " + detail);
            this.code = code;
        }
    }
}
