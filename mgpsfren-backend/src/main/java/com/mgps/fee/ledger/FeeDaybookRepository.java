package com.mgps.fee.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeeDaybookRepository extends JpaRepository<FeeDaybookClosing, FeeDaybookClosing.Key> {
}
