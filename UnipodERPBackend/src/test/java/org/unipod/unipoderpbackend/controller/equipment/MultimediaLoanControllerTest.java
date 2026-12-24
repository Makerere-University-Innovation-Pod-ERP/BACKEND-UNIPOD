package org.unipod.unipoderpbackend.controller.equipment;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.unipod.unipoderpbackend.dto.equipment.LoanResponse;
import org.unipod.unipoderpbackend.dto.equipment.ReturnLoanRequest;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.equipment.LoanService;

class MultimediaLoanControllerTest {
    private final LoanService loans = mock(LoanService.class);
    private final CurrentActor currentActor = mock(CurrentActor.class);
    private final Authentication authentication = mock(Authentication.class);
    private final MultimediaLoanController controller = new MultimediaLoanController(loans, currentActor);

    @Test
    void listsAndActsOnLoansInTheMultimediaDepartmentOnly() {
        LoanResponse response = mock(LoanResponse.class);
        when(loans.list(DepartmentCode.MULTIMEDIA)).thenReturn(List.of(response));
        when(loans.markReturned(any(), any(), any(), any())).thenReturn(response);

        assertSame(response, controller.list().items().get(0));
        assertSame(response, controller.markReturned("LN-1", new ReturnLoanRequest("GOOD"), authentication));

        verify(loans).list(DepartmentCode.MULTIMEDIA);
        verify(loans).markReturned(any(), org.mockito.ArgumentMatchers.eq(DepartmentCode.MULTIMEDIA),
                org.mockito.ArgumentMatchers.eq("LN-1"), org.mockito.ArgumentMatchers.eq("GOOD"));
    }
}
