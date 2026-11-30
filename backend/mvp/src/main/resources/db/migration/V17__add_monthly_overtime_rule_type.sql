alter table pay_policy_rules
    drop constraint ck_pay_policy_rules_type;

alter table pay_policy_rules
    add constraint ck_pay_policy_rules_type check (
        type in ('TIME_OF_DAY', 'DAILY_OVERTIME', 'WEEKLY_OVERTIME',
                 'MONTHLY_OVERTIME', 'DAY_OF_WEEK', 'HOLIDAY')
    );
