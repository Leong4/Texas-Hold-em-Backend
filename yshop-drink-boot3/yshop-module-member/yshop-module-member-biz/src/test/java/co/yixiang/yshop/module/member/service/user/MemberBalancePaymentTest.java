package co.yixiang.yshop.module.member.service.user;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real annotated mapper SQL against isolated H2; optional ephemeral MySQL for concurrent debit. */
class MemberBalancePaymentTest {
    MemberUserServiceImpl service;
    JdbcTemplate jdbc;
    @BeforeEach void setup() throws Exception {
        String url=System.getProperty("member.audit.jdbc-url","jdbc:h2:mem:memberbalance;MODE=MYSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false");
        DriverManagerDataSource ds=new DriverManagerDataSource(url,System.getProperty("member.audit.jdbc-user","sa"),"");
        jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_user(id bigint PRIMARY KEY,now_money decimal(12,2) NOT NULL)");
        jdbc.update("DELETE FROM yshop_user");jdbc.update("INSERT INTO yshop_user(id,now_money) VALUES(90001,10.00)");
        SqlSessionFactoryBean factory=new SqlSessionFactoryBean();factory.setDataSource(ds);
        var sqlFactory=factory.getObject();sqlFactory.getConfiguration().addMapper(MemberUserMapper.class);
        var mapper=new SqlSessionTemplate(sqlFactory).getMapper(MemberUserMapper.class);
        service=new MemberUserServiceImpl();ReflectionTestUtils.setField(service,"memberUserMapper",mapper);
    }
    BigDecimal balance(){return jdbc.queryForObject("SELECT now_money FROM yshop_user WHERE id=90001",BigDecimal.class);}
    @Test void exactBalanceAllowedButInsufficientDebitRejected(){
        service.decPrice(90001L,new BigDecimal("10.00"));assertEquals(0,balance().compareTo(BigDecimal.ZERO));
        var error=assertThrows(ServiceException.class,()->service.decPrice(90001L,new BigDecimal("1.00")));
        assertEquals(1004001002,error.getCode());assertEquals(0,balance().compareTo(BigDecimal.ZERO));
    }
    @Test void negativeAndUnknownMemberNeverCreditOrConsumeBalance(){
        assertThrows(ServiceException.class,()->service.decPrice(90001L,new BigDecimal("-1.00")));
        assertThrows(ServiceException.class,()->service.decPrice(99999L,new BigDecimal("1.00")));
        assertEquals(0,balance().compareTo(new BigDecimal("10.00")));
    }
    @Test void competingOrdersCannotOverdrawSameMember() throws Exception {
        var pool=Executors.newFixedThreadPool(4);
        try{List<Future<Boolean>> attempts=new ArrayList<>();
            for(int i=0;i<8;i++)attempts.add(pool.submit(()->{try{service.decPrice(90001L,new BigDecimal("6.00"));return true;}catch(ServiceException e){return false;}}));
            int success=0;for(var result:attempts)if(result.get(15,TimeUnit.SECONDS))success++;
            assertEquals(1,success);
        }finally{pool.shutdownNow();}
        assertEquals(0,balance().compareTo(new BigDecimal("4.00")));
    }
}
