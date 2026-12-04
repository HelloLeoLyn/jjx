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
}
