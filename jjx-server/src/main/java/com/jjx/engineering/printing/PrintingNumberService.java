package com.jjx.engineering.printing;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.Locale;
/** 持久序列与业务同事务，业务回滚时序列一同回滚。 */
@Service
@RequiredArgsConstructor
public class PrintingNumberService {
    private final PrintingNumberRepository repository;
    @Transactional(propagation=Propagation.MANDATORY)
    public String next(String kind,String prefix) {
        if (prefix==null || prefix.isBlank() || prefix.length()>64 || prefix.codePoints().anyMatch(Character::isISOControl)) throw new BusinessException(422,"编码系列无效");
        String key="PRINT_"+kind+":"+prefix;
        long value=repository.nextValue(key);
        return prefix+"-"+kind+"-"+String.format(Locale.ROOT,"%03d",value);
    }

    /** 色版号：机种号-三位递进序号；同机种累计、不按日期/版本重置，作废或删除不复用。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public String nextStyle(String machineModel) {
        String prefix=machineModel==null?"":machineModel.trim();
        if (prefix.isEmpty() || prefix.length()>80 || prefix.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessException(422,"产品机种号未填写或不合法，请先补齐产品档案机种号");
        }
        long value=repository.nextValue("PRINT_STYLE:"+prefix);
        return prefix+"-"+String.format(Locale.ROOT,"%03d",value);
    }
}
