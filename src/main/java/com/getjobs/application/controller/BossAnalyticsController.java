package com.getjobs.application.controller;

import com.getjobs.application.entity.BossJobDataEntity;
import com.getjobs.application.service.BossService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@CrossOrigin(origins = "*")
@RequestMapping("/api/boss")
public class BossAnalyticsController {

    private final BossService bossService;

    public BossAnalyticsController(BossService bossService) {
        this.bossService = bossService;
    }

    /**
     * 投递分析统计与图表（支持与列表相同的筛选条件）
     */
    @GetMapping("/stats")
    public BossService.StatsResponse getStats(
            @RequestParam(value = "statuses", required = false) String statuses,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "experience", required = false) String experience,
            @RequestParam(value = "degree", required = false) String degree,
            @RequestParam(value = "minK", required = false) Double minK,
            @RequestParam(value = "maxK", required = false) Double maxK,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "filterHeadhunter", required = false) Boolean filterHeadhunter,
            @RequestParam(value = "filterAgency", required = false) Boolean filterAgency
    ) {
        List<String> statusList = parseStatuses(statuses);
        return bossService.getBossStats(
                statusList,
                location,
                experience,
                degree,
                minK,
                maxK,
                keyword,
                Boolean.TRUE.equals(filterHeadhunter),
                Boolean.TRUE.equals(filterAgency)
        );
    }

    /**
     * 岗位列表（分页 + 筛选）
     */
    @GetMapping("/list")
    public BossService.PagedResult list(
            @RequestParam(value = "statuses", required = false) String statuses,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "experience", required = false) String experience,
            @RequestParam(value = "degree", required = false) String degree,
            @RequestParam(value = "minK", required = false) Double minK,
            @RequestParam(value = "maxK", required = false) Double maxK,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "filterHeadhunter", required = false) Boolean filterHeadhunter,
            @RequestParam(value = "filterAgency", required = false) Boolean filterAgency,
            @RequestParam(value = "page", required = false, defaultValue = "1") Integer page,
            @RequestParam(value = "size", required = false, defaultValue = "20") Integer size
    ) {
        List<String> statusList = parseStatuses(statuses);
        return bossService.listBossJobs(
                statusList,
                location,
                experience,
                degree,
                minK,
                maxK,
                keyword,
                page,
                size,
                Boolean.TRUE.equals(filterHeadhunter),
                Boolean.TRUE.equals(filterAgency)
        );
    }

    /**
     * 标记或取消标记岗位（及同公司岗位）为中介，并联动 Boss 公司黑名单
     */
    @PostMapping("/jobs/{id}/agency")
    public ResponseEntity<Map<String, Object>> markAgency(
            @PathVariable("id") Long id,
            @RequestBody(required = false) Map<String, Object> body
    ) {
        boolean agency = true;
        if (body != null && body.containsKey("agency")) {
            Object raw = body.get("agency");
            if (raw instanceof Boolean b) {
                agency = b;
            } else if (raw != null) {
                agency = Boolean.parseBoolean(String.valueOf(raw));
            }
        }
        Map<String, Object> res = bossService.markBossJobAgency(id, agency);
        if (res == null) {
            return ResponseEntity.status(404).body(Map.of(
                    "success", false,
                    "message", "未找到对应岗位记录"
            ));
        }
        return ResponseEntity.ok(res);
    }

    private List<String> parseStatuses(String statuses) {
        if (statuses == null || statuses.trim().isEmpty()) {
            return null;
        }
        return Arrays.stream(statuses.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * 刷新 boss_data（列顺序检查 + VACUUM）
     */
    @GetMapping("/reload")
    public Map<String, Object> reload() {
        return bossService.reloadBossData();
    }

    /**
     * 清空 boss_data 中的岗位分析数据
     */
    @DeleteMapping("/data")
    public Map<String, Object> clearData() {
        return bossService.clearBossData();
    }
}