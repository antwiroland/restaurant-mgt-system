package com.restaurantmanager.core.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.HrIntegrationTestSupport;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.hr.org.StaffCategory;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Settings → Access staff list: server-side search, filters and paging. */
class SettingsStaffSearchIntegrationTest extends HrIntegrationTestSupport {
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private SettingsPermissionRepository settingsPermissionRepository;

    private UserEntity admin;
    private UserEntity ama;
    private UserEntity kojo;
    private UserEntity efua;
    private UUID kitchen;
    private String amaNumber;

    @BeforeEach
    void setUpStaff() throws Exception {
        settingsPermissionRepository.deleteAll();
        BranchEntity accra = branch("ACC");
        admin = staff("Owner", Role.ADMIN, null);
        ama = createUser("Ama Mensah", "+233244111222", "ama.mensah@kenvo.test", "secret123", Role.MANAGER);
        kojo = createUser("Kojo Asante", "+233205551234", "kojo@kenvo.test", "secret123", Role.CHEF);
        efua = createUser("Efua Boateng", "+233277000999", "efua@kenvo.test", "secret123", Role.CASHIER);
        efua.setActive(false);
        efua = userRepository.save(efua);
        createUser("Customer Carl", "+233240000001", "carl@kenvo.test", "secret123", Role.CUSTOMER);

        DepartmentEntity d = new DepartmentEntity();
        d.setCode("KIT-S" + UUID.randomUUID().toString().substring(0, 6));
        d.setName("Kitchen");
        d.setCategory(StaffCategory.KITCHEN);
        d.setBranchId(accra.getId());
        d.setActive(true);
        kitchen = departmentRepository.save(d).getId();

        // Kojo's HR record is linked to his account and sits in the kitchen; Ama's record carries a different first name
        EmployeeEntity kojoRecord = employeeRepository.findById(createEmployee(admin, "Kwadwo", "Asante", accra)).orElseThrow();
        kojoRecord.setUserId(kojo.getId());
        kojoRecord.setDepartment(departmentRepository.findById(kitchen).orElseThrow());
        employeeRepository.save(kojoRecord);
        EmployeeEntity amaRecord = employeeRepository.findById(createEmployee(admin, "Ama", "Mensah-Owusu", accra)).orElseThrow();
        amaRecord.setUserId(ama.getId());
        employeeRepository.save(amaRecord);
        amaNumber = amaRecord.getEmployeeNumber();

        settingsPermissionRepository.save(new SettingsPermissionEntity(ama.getId(), "settings.payroll.view", admin.getId()));
    }

    private JsonNode search(String query) throws Exception {
        return json(getJson("/settings/access/staff" + query, admin).andExpect(status().isOk()));
    }

    private static List<String> names(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("items").forEach(n -> out.add(n.get("name").asText()));
        return out;
    }

    @Test
    void searchesByNameEmailPhoneAndEmployeeNumber() throws Exception {
        assertThat(names(search("?q=kojo"))).containsExactly("Kojo Asante");
        assertThat(names(search("?q=Kwadwo"))).containsExactly("Kojo Asante");            // HR first name
        assertThat(names(search("?q=owusu"))).containsExactly("Ama Mensah");              // HR last name
        assertThat(names(search("?q=ama.mensah@kenvo"))).containsExactly("Ama Mensah");   // e-mail (sign-in)
        assertThat(names(search("?q=0205 551"))).containsExactly("Kojo Asante");        // local phone with a space
        assertThat(names(search("?q=" + amaNumber))).containsExactly("Ama Mensah");       // employee number
        assertThat(names(search("?q=nobody-here")).isEmpty()).isTrue();
        // customers and administrators are never listed
        assertThat(names(search("?q=carl"))).isEmpty();
        assertThat(names(search("?q=owner"))).isEmpty();
        // wildcards are taken literally
        assertThat(names(search("?q=%"))).isEmpty();
    }

    @Test
    void filtersCombineWithSearch() throws Exception {
        assertThat(names(search("?role=CHEF"))).containsExactly("Kojo Asante");
        assertThat(names(search("?status=INACTIVE"))).containsExactly("Efua Boateng");
        assertThat(names(search("?departmentId=" + kitchen))).containsExactly("Kojo Asante");
        assertThat(names(search("?access=GRANTED"))).containsExactly("Ama Mensah");
        assertThat(names(search("?access=NONE&status=ACTIVE&q=a"))).contains("Kojo Asante").doesNotContain("Ama Mensah", "Efua Boateng");
        assertThat(names(search("?q=ama&role=CHEF"))).isEmpty();

        JsonNode row = search("?q=kojo").get("items").get(0);
        assertThat(row.get("departmentName").asText()).isEqualTo("Kitchen");
        assertThat(row.get("firstName").asText()).isEqualTo("Kwadwo");
        assertThat(row.get("active").asBoolean()).isTrue();
        assertThat(search("?q=ama").get("items").get(0).get("permissions").get(0).asText()).isEqualTo("settings.payroll.view");
        // filter choices come with the page
        assertThat(search("").get("roles").toString()).contains("CHEF").doesNotContain("ADMIN", "CUSTOMER");
        assertThat(search("").get("departments").toString()).contains("Kitchen");
    }

    @Test
    void pagesThroughTheFilteredResults() throws Exception {
        for (int i = 0; i < 5; i++) {
            createUser("Pager Waiter " + i, "+23326000000" + i, "pager" + i + "@kenvo.test", "secret123", Role.CASHIER);
        }
        JsonNode first = search("?q=pager&size=2&page=0");
        assertThat(first.get("total").asLong()).isEqualTo(5);
        assertThat(names(first)).containsExactly("Pager Waiter 0", "Pager Waiter 1");
        assertThat(names(search("?q=pager&size=2&page=2"))).containsExactly("Pager Waiter 4");
    }

    @Test
    void onlyAdministratorsMaySearch() throws Exception {
        getJson("/settings/access/staff?q=ama", ama).andExpect(status().isForbidden());
        getJson("/settings/access/staff?role=CUSTOMER", admin).andExpect(status().isBadRequest());
    }
}
