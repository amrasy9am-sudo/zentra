package my.zentra.claims;

import jakarta.persistence.*;

/** The receipt image, kept apart from the claim so lists never load it. */
@Entity
@Table(name = "claim_receipts")
public class ClaimReceipt {
    @Id
    public Long claimId;

    @Column(columnDefinition = "bytea")
    public byte[] data;

    protected ClaimReceipt() {
    }

    public ClaimReceipt(Long claimId, byte[] data) {
        this.claimId = claimId;
        this.data = data;
    }
}
