package com.pzhu.eduadmin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * INC-124 / INC-131 / INC-134 的回归拦截点。
 *
 * <p>本项目的部署口径是不启用 Flyway：DDL 与种子数据只维护在 {@code sql/schema.sql} 与
 * {@code sql/data.sql}，每次部署直接重置库。历史上「排课模板」「家长评价」两个页面的权限码
 * 只写进了 Flyway 迁移 V34/V35，建库种子没跟上，于是重置库后这两个页面对 EDU_ADMIN 全线 403、
 * 左侧菜单不显示、而且「角色权限」配置页因为 {@code permission} 表里查不到码，连手动授权都做不到。</p>
 *
 * <p>这类缺陷之所以能一路带到部署，是因为现有测试体系里没有任何一处比对
 * 「接口声明的权限码」与「种子里的权限码」。本测试就是补上这个拦截点：
 * 只要新增 {@code @RequirePermission} 却忘了在 {@code data.sql} 播种，这里立刻红。</p>
 */
@DisplayName("权限种子覆盖率（INC-124/131/134）")
class PermissionSeedCoverageTest {

    /** {@code @RequirePermission({"a","b"})} 里的字符串字面量。 */
    private static final Pattern ANNOTATION_CODE =
            Pattern.compile("@RequirePermission\\s*\\(\\s*(\\{[^}]*\\}|\"[^\"]+\")", Pattern.DOTALL);
    private static final Pattern STRING_LITERAL = Pattern.compile("\"([^\"]+)\"");

    /** {@code INSERT INTO permission (permission_code, ...)} 段里的第一个字面量即权限码。 */
    private static final Pattern PERMISSION_INSERT =
            Pattern.compile("INSERT\\s+INTO\\s+`?permission`?\\s*\\(([^)]*)\\)\\s*VALUES(.*?);",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ROW_TUPLE = Pattern.compile("\\(([^)]*)\\)");

    @Test
    @DisplayName("后端引用的每个权限码都必须在 data.sql 中播种")
    void everyRequiredPermissionIsSeeded() throws IOException {
        Path repoRoot = locateRepoRoot();
        Path controllerDir = repoRoot.resolve("backend/src/main/java");
        Path dataSql = repoRoot.resolve("sql/data.sql");

        assertThat(Files.exists(dataSql))
                .as("必须能找到 sql/data.sql（当前工作目录=%s）", Paths.get("").toAbsolutePath())
                .isTrue();

        Set<String> required = collectRequiredPermissions(controllerDir);
        Set<String> seeded = collectSeededPermissions(dataSql);

        // 抽查：确保解析本身没失效（本轮修复前这两个码正是缺失项）
        assertThat(required).as("应能解析出接口声明的权限码").isNotEmpty();
        assertThat(seeded).as("应能解析出 data.sql 播种的权限码").isNotEmpty();

        List<String> missing = required.stream()
                .filter(code -> !seeded.contains(code))
                .sorted()
                .collect(Collectors.toList());

        assertThat(missing)
                .as("以下权限码被 @RequirePermission 引用但未在 sql/data.sql 播种，重置库后对应页面必然 403")
                .isEmpty();
    }

    @Test
    @DisplayName("V34/V35 的两个码已并入种子，且 sys_menu 有对应菜单行")
    void evaluationAndScheduleTemplateAreSeeded() throws IOException {
        Path repoRoot = locateRepoRoot();
        String data = Files.readString(repoRoot.resolve("sql/data.sql"), StandardCharsets.UTF_8);

        for (String code : List.of("menu:evaluation", "menu:schedule-template")) {
            assertThat(data)
                    .as("%s 必须同时出现在 permission 与 role_permission 种子中", code)
                    .contains("INSERT INTO permission");
            assertThat(countOccurrences(data, "'" + code + "'"))
                    .as("%s 至少要被播种 1 次权限行 + 2 次角色授权行", code)
                    .isGreaterThanOrEqualTo(3);
        }
        // 菜单行：重置库后左侧必须能看到这两个入口
        assertThat(data).contains("/edu/evaluations");
        assertThat(data).contains("/edu/schedule-templates");
    }

    // ==================== 解析工具 ====================

    private Set<String> collectRequiredPermissions(Path sourceDir) throws IOException {
        try (Stream<Path> files = Files.walk(sourceDir)) {
            return files.filter(p -> p.toString().endsWith(".java"))
                    .flatMap(p -> {
                        try {
                            return Stream.of(Files.readString(p, StandardCharsets.UTF_8));
                        } catch (IOException e) {
                            return Stream.empty();
                        }
                    })
                    .flatMap(content -> {
                        Matcher m = ANNOTATION_CODE.matcher(content);
                        Set<String> codes = new java.util.LinkedHashSet<>();
                        while (m.find()) {
                            Matcher lit = STRING_LITERAL.matcher(m.group(1));
                            while (lit.find()) {
                                codes.add(lit.group(1));
                            }
                        }
                        return codes.stream();
                    })
                    .filter(code -> code.startsWith("menu:") || code.startsWith("api:"))
                    .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        }
    }

    private Set<String> collectSeededPermissions(Path dataSql) throws IOException {
        String data = Files.readString(dataSql, StandardCharsets.UTF_8);
        Set<String> codes = new java.util.LinkedHashSet<>();
        Matcher blocks = PERMISSION_INSERT.matcher(data);
        while (blocks.find()) {
            Matcher rows = ROW_TUPLE.matcher(blocks.group(2));
            while (rows.find()) {
                String firstCell = rows.group(1).split(",")[0].trim();
                if (firstCell.length() >= 2 && firstCell.startsWith("'") && firstCell.endsWith("'")) {
                    codes.add(firstCell.substring(1, firstCell.length() - 1));
                }
            }
        }
        return codes;
    }

    private int countOccurrences(String text, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    /** 从当前工作目录逐级上溯，定位含 {@code sql/data.sql} 的仓库根（兼容 IDE 与 Maven 两种 cwd）。 */
    private Path locateRepoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && current != null; i++) {
            if (Files.exists(current.resolve("sql/data.sql"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("未能定位仓库根目录（找不到 sql/data.sql），起始目录="
                + Paths.get("").toAbsolutePath());
    }
}
