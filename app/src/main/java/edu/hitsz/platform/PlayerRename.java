package edu.hitsz.platform;

import android.content.Context;

import java.util.List;

import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.dao.ScoreRecordDao;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetResult;

/**
 * @brief 改名：本机历史记录与云端榜单一起改，保证「一个客户端只有一个用户」。
 * <p>
 * 只改名字，不改成绩与达成时间。三档难度的排行榜、以及云端三模式总榜和每个
 * 挑战分片都要同步，否则旧名字会继续留在榜上，看起来像两个人。
 * <p>
 * 本机改写是同步的（很快，几十条记录）；云端同步要发 HTTP，交给调用方放到
 * 后台线程，这里只做「能做的部分」，返回值说明云端是否也成功。
 */
public final class PlayerRename {

    /** @brief 工具类不允许实例化。 */
    private PlayerRename() {
    }

    /**
     * @brief 改名结果。
     */
    public static final class Result {
        /** @brief 本机被改写的记录条数。 */
        public final int localRecords;
        /** @brief 云端是否成功同步。 */
        public final boolean cloudSynced;
        /** @brief 云端失败原因，成功时为空串。 */
        public final String message;

        /**
         * @brief 创建结果。
         *
         * @param localRecords 本机改写条数
         * @param cloudSynced  云端是否同步
         * @param message      云端失败原因
         */
        Result(int localRecords, boolean cloudSynced, String message) {
            this.localRecords = localRecords;
            this.cloudSynced = cloudSynced;
            this.message = message == null ? "" : message;
        }
    }

    /**
     * @brief 本机改名：三档难度的排行榜一起改。
     * <p>
     * 调用前应确保 {@code ScoreRecordDaoFactory} 已安装（界面层在 onCreate 里做）。
     *
     * @param context 任意 Context
     * @param from    旧用户名
     * @param to      新用户名
     * @return 被改写的记录条数
     */
    public static int renameLocal(Context context, List<String> difficulties, String from, String to) {
        String oldName = PlayerNameRules.sanitize(from);
        String newName = PlayerNameRules.sanitize(to);
        if (!PlayerNameRules.isUsable(oldName) || !PlayerNameRules.isUsable(newName)
                || oldName.equals(newName)) {
            return 0;
        }
        int changed = 0;
        for (String difficulty : difficulties) {
            ScoreRecordDao dao = ScoreRecordDaoFactory.create(difficulty);
            changed += dao.renamePlayer(oldName, newName);
        }
        return changed;
    }

    /**
     * @brief 完整改名：先改本机，再尝试同步云端。
     * <p>
     * 云端失败不回滚本机：本机改了名字，成绩并没有丢，下次联网时重试即可。
     * 反过来先同步云端再改本机，一旦本机失败就会变成「云端是新人、本机是旧人」，
     * 更难收拾。
     *
     * @param context      任意 Context
     * @param service      已构造好的服务，可以为 {@code null}（不联网）
     * @param difficulties 需要改名的难度键
     * @param from         旧用户名
     * @param to           新用户名
     * @return 结果
     */
    public static Result rename(Context context, LeaderboardService service,
            List<String> difficulties, String from, String to) {
        String oldName = PlayerNameRules.sanitize(from);
        String newName = PlayerNameRules.sanitize(to);
        int local = renameLocal(context, difficulties, oldName, newName);
        PlayerNameStore.save(context, newName);
        if (service == null || !service.canUpload()) {
            return new Result(local, false, "未配置上传凭据");
        }
        NetResult<Integer> cloud = service.renamePlayer(oldName, newName);
        return new Result(local, cloud.isOk(), cloud.isOk() ? "" : cloud.message);
    }

    /**
     * @brief 只改本机名字，不动排行榜。
     *
     * @param context 任意 Context
     * @param name    新名字
     */
    public static void setOnlyName(Context context, String name) {
        PlayerNameStore.save(context, PlayerNameRules.sanitize(name));
    }
}
