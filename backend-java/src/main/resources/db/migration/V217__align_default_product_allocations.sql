-- The source columns on members hold total Savings, Shares and Welfare. The matching default-product
-- rows in member_fund_balances must therefore hold only the unallocated remainder after named products
-- (School Fees, Development, etc.), so summing products reproduces the source total without duplication.

UPDATE member_fund_balances default_balance
SET balance = GREATEST(
    CASE default_balance.fund_code
        WHEN 'savings' THEN member_row.savings_balance
        WHEN 'shares' THEN member_row.shares_balance
        WHEN 'welfare' THEN member_row.welfare_balance
        ELSE default_balance.balance
    END - COALESCE((
        SELECT SUM(product_balance.balance)
        FROM member_fund_balances product_balance
        JOIN financial_products product
          ON product.tenant_id = product_balance.tenant_id
         AND LOWER(product.ledger_code) = LOWER(product_balance.fund_code)
        WHERE product_balance.member_id = default_balance.member_id
          AND product.product_type = default_balance.fund_code
          AND LOWER(product.ledger_code) <> LOWER(default_balance.fund_code)
    ), 0),
    0
)
FROM members member_row
WHERE member_row.id = default_balance.member_id
  AND default_balance.fund_code IN ('savings', 'shares', 'welfare');
