package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.PrintingNumberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 色版新增统一取号：机种号来自产品档案；空机种必须提示补齐，不用产品编码猜测。 */
@Service
@RequiredArgsConstructor
public class FilmStyleNumberService {
    private final FilmLedgerQuery products;
    private final PrintingNumberService numbers;

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(long productId) {
        String machineModel = products.productMachineModel(productId);
        if (machineModel == null || machineModel.isBlank()) {
            throw new BusinessException(422, "产品机种号未填写，请先补齐产品档案机种号");
        }
        return numbers.nextStyle(machineModel);
    }
}
