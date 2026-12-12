package com.jjx.sales.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.core.page.PageResult;
import com.jjx.sales.domain.vo.OrderPriceHistoryVO;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderPriceHistoryQueryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 销售订单历史价格分页查询。 */
@Service
@RequiredArgsConstructor
public class OrderPriceHistoryService {
    private final OrderPriceHistoryQueryMapper queryMapper;

    public PageResult<OrderPriceHistoryVO> page(Long customerId, Integer pageNum, Integer pageSize) {
        int safePageNum = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int safePageSize = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        Page<OrderPriceHistoryVO> page = queryMapper.selectHistoryPage(
                new Page<>(safePageNum, safePageSize),
                customerId,
                SalesOrderStatusEnum.CANCELLED.getValue());
        return PageResult.of(page, page.getRecords());
    }
}
