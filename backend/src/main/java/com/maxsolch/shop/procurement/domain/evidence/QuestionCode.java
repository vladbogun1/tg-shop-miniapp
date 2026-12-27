package com.maxsolch.shop.procurement.domain.evidence;

/** The closed list of questions a supply may ask (docs of the section: concept, chapter 7). */
public enum QuestionCode {
    /** a similar order is already in the shop */
    Q1,
    /** one position or two */
    Q2,
    /** a part of the document is missing */
    Q3,
    /** the model code */
    Q4,
    /** the colour */
    Q5,
    /** base, surface, packaging, size */
    Q6,
    /** how it differs from a product of the shop */
    Q7,
    /** a quantity, a price, the total */
    Q8,
    /** a strange purchase price */
    Q9,
    /** what a discount or a fee belongs to */
    Q10,
    /** how the delivery is paid */
    Q11,
    /** why the goods were free */
    Q12,
    /** the counts differ */
    Q13,
    /** goods nobody ordered */
    Q14,
    /** what happens to the units that did not come */
    Q15,
    /** damaged units */
    Q16,
    /** which product the buyer really got */
    Q17,
    /** the people waiting in the queue */
    Q18
}
