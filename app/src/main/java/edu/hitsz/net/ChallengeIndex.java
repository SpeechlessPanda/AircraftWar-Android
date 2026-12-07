package edu.hitsz.net;

import java.util.ArrayList;
import java.util.List;

/**
 * @brief 挑战索引：远端有哪些挑战、当前用哪个。
 * <p>
 * 与 {@code challenges/index.json} 对应。{@code latest} 为空表示远端还没有
 * 任何挑战，此时界面显示「还没有可用挑战」而不是报错。
 */
public final class ChallengeIndex {

    /** @brief 当前挑战标识，可能为空串。 */
    private final String latest;
    /** @brief 所有挑战标识，按创建时间倒序。 */
    private final List<String> ids;

    /**
     * @brief 创建索引。
     *
     * @param latest 当前挑战标识
     * @param ids    全部标识
     */
    public ChallengeIndex(String latest, List<String> ids) {
        this.latest = latest == null ? "" : latest;
        this.ids = ids;
    }

    /**
     * @brief 返回当前挑战标识。
     * @return 标识，可能为空串
     */
    public String latest() {
        return latest;
    }

    /**
     * @brief 返回全部挑战标识。
     * @return 标识列表
     */
    public List<String> ids() {
        return ids;
    }

    /**
     * @brief 是否有可用挑战。
     * @return {@code latest} 非空时返回 {@code true}
     */
    public boolean hasChallenge() {
        return !latest.isEmpty();
    }

    /**
     * @brief 解析索引文件。
     *
     * @param text 正文
     * @return 索引；格式非法时返回空索引
     */
    public static ChallengeIndex parse(String text) {
        if (text == null || text.trim().isEmpty()) {
            return new ChallengeIndex("", new ArrayList<String>());
        }
        java.util.Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            return new ChallengeIndex("", new ArrayList<String>());
        }
        List<String> ids = new ArrayList<>();
        if (root.get("challenges") instanceof List) {
            for (Object item : (List<?>) root.get("challenges")) {
                if (item instanceof java.util.Map) {
                    Object id = ((java.util.Map<?, ?>) item).get("id");
                    if (id instanceof String && !((String) id).trim().isEmpty()) {
                        ids.add(((String) id).trim());
                    }
                }
            }
        }
        Object latest = root.get("latest");
        String latestId = latest instanceof String ? ((String) latest).trim() : "";
        if (latestId.isEmpty() && !ids.isEmpty()) {
            latestId = ids.get(0);
        }
        return new ChallengeIndex(latestId, ids);
    }
}
