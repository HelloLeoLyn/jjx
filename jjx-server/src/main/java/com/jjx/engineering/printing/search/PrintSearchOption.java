package com.jjx.engineering.printing.search;

import lombok.Data;

/** 印刷资源统一搜索入参（dev-20261125-011）。 */
@Data
public class PrintSearchOption {
    /** 搜索词：空白分词，多词 AND */
    private String q;
    private Integer pageNum = 1;
    private Integer pageSize = 10;
    /** 场景：NEW_VERSION / RELEASE / PLATE（仅实体网版） / PRODUCTION（受控场景需带上下文） */
    private String scene;
    private Long productId;
    private Long sampleOrderId;
    private Long specVersionId;
    private Long routingItemId;
    private Long executionId;
    /** 补网版时锁定原菲林版本和样式，不允许默默换版。 */
    private Long boundVersionId;
    private String boundStyleNo;
}
