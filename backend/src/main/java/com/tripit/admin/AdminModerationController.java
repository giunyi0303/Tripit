package com.tripit.admin;

import java.security.Principal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminModerationController {
    private static final int PAGE_SIZE = 20;
    private final AdminModerationMapper mapper;

    @GetMapping("/overview")
    public AdminModerationMapper.PendingCounts overview() {
        return mapper.pendingCounts();
    }

    @GetMapping("/products")
    public Page<AdminModerationMapper.ProductRow> products(
            @RequestParam(defaultValue = "") @Size(max = 100) String query,
            @RequestParam(defaultValue = "REPORTED") ProductFilter filter,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return page(mapper.findProducts(query.strip(), filter.name(), (long) page * PAGE_SIZE, PAGE_SIZE + 1));
    }

    @GetMapping("/products/{id}")
    public ProductDetail product(@PathVariable long id) {
        var product = mapper.findProduct(id);
        if (product == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new ProductDetail(product, mapper.findEvents(id, null));
    }

    @GetMapping("/products/{id}/issues")
    public Page<AdminModerationMapper.ReportRow> productIssues(@PathVariable long id,
                                                              @RequestParam(defaultValue = "0") @Min(0) int page) {
        if (mapper.findProduct(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return page(mapper.findReports(id, null, (long) page * PAGE_SIZE, PAGE_SIZE + 1));
    }

    @PostMapping("/products/{id}/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void stopProduct(@PathVariable long id, @Valid @RequestBody ReasonRequest request, Principal principal) {
        var current = mapper.lockProduct(id);
        if (current == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (current.adminStopped()) {
            if (sameLastEvent(id, null, "STOP_PRODUCT", request.reason().strip())) return;
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (mapper.stopProduct(id, request.version()) != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        mapper.insertEvent(id, null, "STOP_PRODUCT", request.reason().strip(), principal.getName());
    }

    @GetMapping("/members")
    public Page<AdminModerationMapper.MemberRow> members(
            @RequestParam(defaultValue = "") @Size(max = 100) String query,
            @RequestParam(defaultValue = "ALL") MemberFilter filter,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return page(mapper.findMembers(query.strip(), filter.name(), (long) page * PAGE_SIZE, PAGE_SIZE + 1));
    }

    @GetMapping("/members/{id}")
    public MemberDetail member(@PathVariable long id) {
        var member = mapper.findMember(id);
        if (member == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new MemberDetail(member, mapper.findEvents(null, id));
    }

    @GetMapping("/members/{id}/trades")
    public Page<AdminModerationMapper.TradeRow> trades(@PathVariable long id,
                                                      @RequestParam(defaultValue = "0") @Min(0) int page) {
        if (mapper.findMember(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return page(mapper.findTrades(id, (long) page * PAGE_SIZE, PAGE_SIZE + 1));
    }

    @GetMapping("/members/{id}/issues")
    public Page<AdminModerationMapper.ReportRow> memberIssues(@PathVariable long id,
                                                             @RequestParam(defaultValue = "0") @Min(0) int page) {
        if (mapper.findMember(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return page(mapper.findReports(null, id, (long) page * PAGE_SIZE, PAGE_SIZE + 1));
    }

    @PostMapping("/members/{id}/restriction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void restrictMember(@PathVariable long id, @Valid @RequestBody RestrictionRequest request, Principal principal) {
        var member = mapper.lockMember(id);
        if (member == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if ("ADMIN".equals(member.role()) || !"ACTIVE".equals(member.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "활성 일반 회원만 거래 이용 제한을 변경할 수 있어요.");
        }
        String action = request.restricted() ? "RESTRICT_MEMBER" : "RESTORE_MEMBER";
        if (member.tradingRestricted() == request.restricted()) {
            if (sameLastEvent(null, id, action, request.reason().strip())) return;
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (mapper.restrictMember(id, request.restricted(), request.version()) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        mapper.insertEvent(null, id, action, request.reason().strip(), principal.getName());
    }

    private boolean sameLastEvent(Long productId, Long memberId, String action, String reason) {
        var events = mapper.findEvents(productId, memberId);
        return !events.isEmpty() && action.equals(events.get(0).action()) && reason.equals(events.get(0).reason());
    }

    private static <T> Page<T> page(List<T> rows) {
        boolean hasNext = rows.size() > PAGE_SIZE;
        return new Page<>(hasNext ? rows.subList(0, PAGE_SIZE) : rows, hasNext);
    }

    public enum ProductFilter { ALL, REPORTED, STOPPED }
    public enum MemberFilter { ALL, REPORTED, RESTRICTED }
    public record Page<T>(List<T> items, boolean hasNext) {}
    public record ProductDetail(AdminModerationMapper.ProductRow product, List<AdminModerationMapper.Event> history) {}
    public record MemberDetail(AdminModerationMapper.MemberRow member, List<AdminModerationMapper.Event> history) {}
    public record ReasonRequest(@NotBlank @Size(max = 500) String reason, @NotNull @Min(0) Integer version) {}
    public record RestrictionRequest(@NotBlank @Size(max = 500) String reason, @NotNull @Min(0) Integer version,
                                     @NotNull Boolean restricted) {}
}
