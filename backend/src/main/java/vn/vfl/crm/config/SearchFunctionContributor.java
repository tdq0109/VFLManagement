package vn.vfl.crm.config;

import org.hibernate.boot.model.FunctionContributions;
import org.hibernate.boot.model.FunctionContributor;
import org.hibernate.type.StandardBasicTypes;

/**
 * Makes the database function {@code vfl_fold(text)} (V79) callable from JPQL with a String result,
 * so repository queries can write {@code vfl_fold(c.fullName) LIKE vfl_fold(CONCAT('%', :q, '%'))}.
 * Registered through {@code META-INF/services/org.hibernate.boot.model.FunctionContributor}.
 */
public class SearchFunctionContributor implements FunctionContributor {

    @Override
    public void contributeFunctions(FunctionContributions contributions) {
        contributions.getFunctionRegistry().registerPattern(
                "vfl_fold",
                "vfl_fold(?1)",
                contributions.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.STRING));
    }
}
