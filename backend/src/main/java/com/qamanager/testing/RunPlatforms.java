package com.qamanager.testing;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 실행 항목을 나누는 OS 키. 항목의 platform 이 null(구분 없는 공통)이면 COMMON 으로 다룬다. */
final class RunPlatforms {

    static final String COMMON = "COMMON";
    /** 화면에 보이는 순서 */
    private static final List<String> ORDER = List.of("PC", "ANDROID", "IOS", COMMON);
    private static final Map<String, String> LABELS = Map.of("PC", "PC", "ANDROID", "Android", "IOS", "iOS");

    private RunPlatforms() {}

    static String key(String platform) {
        return platform == null ? COMMON : platform;
    }

    /** 응답용 — COMMON 은 null */
    static String platform(String key) {
        return COMMON.equals(key) ? null : key;
    }

    static String label(String key) {
        return LABELS.getOrDefault(key, key);
    }

    static int compare(String a, String b) {
        return Integer.compare(ORDER.indexOf(a), ORDER.indexOf(b));
    }

    /** 중복 없이 화면 순서로 */
    static List<String> sorted(Collection<String> keys) {
        TreeSet<String> out = new TreeSet<>(RunPlatforms::compare);
        out.addAll(keys);
        return List.copyOf(out);
    }

    /** 런 시나리오 id → 실행 항목이 있는 OS 키 */
    static Map<Long, List<String>> bySuite(TestRunCaseRepository repository, Collection<Long> runSuiteIds) {
        if (runSuiteIds.isEmpty()) return Map.of();
        Map<Long, TreeSet<String>> keys = new HashMap<>();
        for (Object[] row : repository.findPlatformsBySuites(runSuiteIds)) {
            keys.computeIfAbsent((Long) row[0], k -> new TreeSet<>(RunPlatforms::compare)).add(key((String) row[1]));
        }
        Map<Long, List<String>> out = new HashMap<>();
        keys.forEach((id, set) -> out.put(id, List.copyOf(set)));
        return out;
    }
}
