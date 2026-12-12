package edu.hitsz.support;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 纯 JVM 的 Context 替身：只提供 SharedPreferences。
 * <p>
 * 为什么不用 Robolectric：项目用 JUnit Platform 跑测试，而 Robolectric 4 只提供
 * JUnit 4 的 Runner；为两个偏好类引入整套 Android 运行时（首跑要几十秒）不划算。
 * <p>
 * {@link Context} 是抽象类而非接口，不能用 {@code Proxy}，因此这里继承
 * {@link ContextWrapper}：构造函数传 {@code null} 基类即可，只覆写用到的方法。
 * 需要 Context 的偏好类调用 {@code getSharedPreferences(name, mode)} 时，
 * 覆写版本忽略 mode，直接返回内存实现。
 * <p>
 * 刻意只支持这一个能力：被测代码一旦开始依赖别的 Context 方法，就会落到
 * 父类的空实现上抛 {@link UnsupportedOperationException}，测试立刻失败，
 * 而不是静默拿到错误结果。
 */
public final class FakeContext extends ContextWrapper {

    /** @brief 文件名 → 内存偏好，进程内共享，模拟同一设备的不同页面。 */
    private static final Map<String, InMemoryPrefs> PREFS = new HashMap<>();

    /**
     * @brief 创建。
     */
    private FakeContext() {
        super(null);
    }

    /**
     * @brief 创建一个使用内存偏好的 Context。
     *
     * @return Context
     */
    public static Context create() {
        return new FakeContext();
    }

    /**
     * @brief 清空所有内存偏好，供每个用例开头调用。
     */
    public static synchronized void reset() {
        PREFS.clear();
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefsFor(name);
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    /**
     * @brief 取（或新建）内存偏好。
     *
     * @param name 文件名
     * @return 偏好
     */
    private static synchronized InMemoryPrefs prefsFor(String name) {
        return PREFS.computeIfAbsent(name, InMemoryPrefs::new);
    }

    /**
     * @brief 内存版 SharedPreferences：apply 与 commit 都是同步写。
     */
    private static final class InMemoryPrefs implements SharedPreferences {

        /** @brief 文件名，用于调试。 */
        private final String name;
        /** @brief 数据。 */
        private final Map<String, Object> values = new HashMap<>();
        /** @brief 注册的监听器。 */
        private final List<OnSharedPreferenceChangeListener> listeners = new ArrayList<>();

        /**
         * @brief 创建。
         *
         * @param name 文件名
         */
        InMemoryPrefs(String name) {
            this.name = name;
        }

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(values);
        }

        @Override
        public String getString(String key, String defValue) {
            Object value = values.get(key);
            return value instanceof String ? (String) value : defValue;
        }

        @Override
        public java.util.Set<String> getStringSet(String key, java.util.Set<String> defValues) {
            Object value = values.get(key);
            @SuppressWarnings("unchecked")
            java.util.Set<String> set = value instanceof java.util.Set
                    ? (java.util.Set<String>) value : defValues;
            return set;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer) value : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object value = values.get(key);
            return value instanceof Long ? (Long) value : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object value = values.get(key);
            return value instanceof Float ? (Float) value : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : defValue;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new InMemoryEditor();
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            listeners.add(listener);
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            listeners.remove(listener);
        }

        @Override
        public String toString() {
            return "InMemoryPrefs(" + name + ")";
        }

        /** @brief 编辑事务：先缓存，commit/apply 时一次写入并通知。 */
        private final class InMemoryEditor implements Editor {
            /** @brief 待写入。 */
            private final Map<String, Object> pending = new HashMap<>();
            /** @brief 待删除。 */
            private final List<String> removed = new ArrayList<>();
            /** @brief 是否 clear。 */
            private boolean clearRequested;

            @Override
            public Editor putString(String key, String value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putStringSet(String key, java.util.Set<String> value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                removed.add(key);
                return this;
            }

            @Override
            public Editor clear() {
                clearRequested = true;
                return this;
            }

            @Override
            public boolean commit() {
                if (clearRequested) {
                    values.clear();
                }
                for (String key : removed) {
                    values.remove(key);
                }
                values.putAll(pending);
                for (OnSharedPreferenceChangeListener listener : new ArrayList<>(listeners)) {
                    for (String key : pending.keySet()) {
                        listener.onSharedPreferenceChanged(InMemoryPrefs.this, key);
                    }
                }
                return true;
            }

            @Override
            public void apply() {
                commit();
            }
        }
    }
}
