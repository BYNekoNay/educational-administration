package com.pzhu.eduadmin.modules.finance.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteRequest;
import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;
import com.pzhu.eduadmin.modules.finance.service.PricingService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 统一计价与套餐/优惠券管理（V23）。
 *
 * <p>家长预览必须校验 parent_student 绑定；管理端写接口要求 menu:pricing 权限。</p>
 */
@RestController
@RequestMapping("/api/finance")
@RequiredArgsConstructor
public class PricingController {

    private final PricingService pricingService;
    private final ParentStudentMapper parentStudentMapper;

    // ---- 统一计价预览 ----

    @PostMapping("/pricing/preview")
    @RequireRole({"SUPER_ADMIN", "FINANCE", "PARENT"})
    public Result<PricingQuoteVO> preview(@Valid @RequestBody PricingQuoteRequest request) {
        LoginUser user = CurrentUserHolder.get();
        if ("PARENT".equals(user.getRoleCode())) {
            if (request.getStudentId() == null) {
                throw new BusinessException(400, "请选择学员");
            }
            Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                    .eq(ParentStudent::getParentUserId, user.getUserId())
                    .eq(ParentStudent::getStudentId, request.getStudentId()));
            if (binding == null || binding == 0) {
                throw new BusinessException(403, "您与该学员没有绑定关系");
            }
        }
        return Result.success(pricingService.quote(request.getCourseId(), request.getPackageId(),
                request.getPromotionCode(), request.getLessons(), request.getStudentId()));
    }

    // ---- 阶梯课时包 ----

    @GetMapping("/packages")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<List<CoursePackage>> listPackages(@RequestParam(required = false) Long courseId) {
        return Result.success(pricingService.listPackages(courseId, false));
    }

    @PostMapping("/packages")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<CoursePackage> createPackage(@Valid @RequestBody CoursePackage pkg) {
        stripPackageFields(pkg);
        pkg.setId(null);
        return Result.success(pricingService.createPackage(pkg));
    }

    @PutMapping("/packages/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<CoursePackage> updatePackage(@PathVariable Long id,
                                               @Valid @RequestBody CoursePackage pkg) {
        stripPackageFields(pkg);
        pkg.setId(id);
        return Result.success(pricingService.updatePackage(pkg));
    }

    @DeleteMapping("/packages/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<Void> deletePackage(@PathVariable Long id) {
        pricingService.deletePackage(id);
        return Result.success();
    }

    // ---- 优惠券 ----

    @GetMapping("/promotions")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<List<Promotion>> listPromotions() {
        return Result.success(pricingService.listPromotions());
    }

    @PostMapping("/promotions")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<Promotion> createPromotion(@Valid @RequestBody Promotion promotion) {
        stripPromotionFields(promotion);
        promotion.setId(null);
        return Result.success(pricingService.createPromotion(promotion));
    }

    @PutMapping("/promotions/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<Promotion> updatePromotion(@PathVariable Long id,
                                             @Valid @RequestBody Promotion promotion) {
        stripPromotionFields(promotion);
        promotion.setId(id);
        return Result.success(pricingService.updatePromotion(promotion));
    }

    @PutMapping("/promotions/{id}/status")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission("menu:pricing")
    public Result<Promotion> togglePromotion(@PathVariable Long id,
                                             @RequestParam Integer status) {
        return Result.success(pricingService.togglePromotion(id, status));
    }

    // ---- 家长端：课程在售课时包 ----

    @GetMapping("/parent/courses/{courseId}/packages")
    @RequireRole("PARENT")
    public Result<List<CoursePackage>> parentPackages(@PathVariable Long courseId) {
        return Result.success(pricingService.listPackages(courseId, true));
    }

    private void stripPackageFields(CoursePackage pkg) {
        pkg.setCreateTime(null);
        pkg.setUpdateTime(null);
        pkg.setIsDeleted(null);
        pkg.setCourseName(null);
    }

    private void stripPromotionFields(Promotion promotion) {
        promotion.setCreateTime(null);
        promotion.setUpdateTime(null);
        promotion.setIsDeleted(null);
    }
}
